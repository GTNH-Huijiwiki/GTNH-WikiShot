package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * The GregTech types the rotor overlay needs, reached by name and resolved once.
 *
 * <p>
 * GregTech is not on this project's compile classpath and is treated as optional everywhere else in this module, so
 * the three types below are looked up reflectively and cached — the same shape as {@link GtHeatingCoilAccess}. A
 * client without GregTech, or with a version that moved a class or a signature, loses the rotor parameter and keeps
 * ordinary previews instead of failing to build.
 * </p>
 *
 * <p>
 * Reflection is used for exactly five things, and all but the last are GregTech entry points rather than
 * conveniences:
 * </p>
 *
 * <ul>
 * <li>{@code IGregTechTileEntity} — the machine TileEntity contract. Its {@code isActive()} and
 * {@code setActive(boolean)} are the game's own active/redstone channel, the one {@code IMetaTileEntity} tells
 * machines to use for a state that is not texture information.</li>
 * <li>{@code IMetaTileEntity.onValueUpdate(byte)} — the per-class custom-data channel, and the only way to reach
 * the large turbine's client-side turbine flag: it is written nowhere else, and never by NBT.</li>
 * <li>{@code IMetaTileEntity.onTextureUpdate()} — the machines' public "re-register my overlay" entry point. It is
 * a {@code default} no-op on the interface, so a machine that does not implement it accepts the call and does
 * nothing.</li>
 * <li>{@code RenderOverlay} — the static nine-cell table itself. Reading it back is how this feature proves it
 * registered anything at all, and {@code onWorldUnload} is how the entry is dropped again.</li>
 * <li>one plain boolean field, {@code MTEHatchTurbine.mHasTurbine} — the only thing here that is not an entry point.
 * The rotor hatch decides whether it has a rotor from this field when it is not the server, and nothing on this
 * side writes it: not NBT, not a setter, only a GT++ packet that a snapshot world will never receive.</li>
 * </ul>
 *
 * <p>
 * No method here catches invocation failures. The caller does, once, because a rotor overlay that cannot be
 * registered must lose the overlay and not the picture.
 * </p>
 */
final class GtRotorOverlayAccess {

    private static final String TILE_CONTRACT = "gregtech.api.interfaces.tileentity.IGregTechTileEntity";
    private static final String META_TILE_CONTRACT = "gregtech.api.interfaces.metatileentity.IMetaTileEntity";
    private static final String OVERLAY_TABLE = "gregtech.api.render.RenderOverlay";

    /** Resolved boolean fields, keyed by class name and field name together. Written once per pair. */
    private static final Map<String, Field> booleanFields = new ConcurrentHashMap<>();

    private static volatile GtRotorOverlayAccess resolved;
    private static volatile boolean attempted;
    private static volatile String failure = "";

    private final Class<?> tileContract;
    private final Class<?> metaTileContract;
    private final Method getMetaTileEntity;
    private final Method isActive;
    private final Method setActive;
    private final Method onValueUpdate;
    private final Method onTextureUpdate;
    private final Method overlayAt;
    private final Method unregisterWorld;

    private GtRotorOverlayAccess(Class<?> tileContract, Class<?> metaTileContract, Method getMetaTileEntity,
        Method isActive, Method setActive, Method onValueUpdate, Method onTextureUpdate, Method overlayAt,
        Method unregisterWorld) {
        this.tileContract = tileContract;
        this.metaTileContract = metaTileContract;
        this.getMetaTileEntity = getMetaTileEntity;
        this.isActive = isActive;
        this.setActive = setActive;
        this.onValueUpdate = onValueUpdate;
        this.onTextureUpdate = onTextureUpdate;
        this.overlayAt = overlayAt;
        this.unregisterWorld = unregisterWorld;
    }

    /**
     * The resolved handles, or {@code null} when this client cannot drive a rotor overlay. Cheap after the first call.
     */
    static GtRotorOverlayAccess resolved() {
        GtRotorOverlayAccess current = resolved;
        if (attempted) return current;
        synchronized (GtRotorOverlayAccess.class) {
            if (!attempted) {
                current = create();
                resolved = current;
                attempted = true;
            }
            return resolved;
        }
    }

    /** Why rotor overlays cannot be driven here, or {@code ""} when they can. Never throws. */
    static String unavailableReason() {
        resolved();
        return failure;
    }

    private static GtRotorOverlayAccess create() {
        try {
            Class<?> tileContract = load(TILE_CONTRACT);
            Class<?> metaTileContract = load(META_TILE_CONTRACT);
            Class<?> overlayTable = load(OVERLAY_TABLE);
            return new GtRotorOverlayAccess(
                tileContract,
                metaTileContract,
                tileContract.getMethod("getMetaTileEntity"),
                tileContract.getMethod("isActive"),
                tileContract.getMethod("setActive", boolean.class),
                metaTileContract.getMethod("onValueUpdate", byte.class),
                metaTileContract.getMethod("onTextureUpdate"),
                overlayTable.getMethod("get", IBlockAccess.class, int.class, int.class, int.class),
                overlayTable.getMethod("onWorldUnload", World.class));
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError missing) {
            failure = "GregTech rotor overlay entry points unavailable (" + missing + ")";
            return null;
        } catch (RuntimeException missing) {
            failure = missing.getClass()
                .getSimpleName() + ": "
                + missing.getMessage();
            return null;
        }
    }

    private static Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, GtRotorOverlayAccess.class.getClassLoader());
    }

    /** Whether this TileEntity is a GregTech machine, i.e. the block's own meta tile entity holder. */
    boolean isMachine(TileEntity tile) {
        return tile != null && tileContract.isInstance(tile);
    }

    /** The machine behind a TileEntity, or {@code null} when it has none. */
    Object metaTileEntity(TileEntity tile) {
        return invoke(getMetaTileEntity, tile);
    }

    /** Whether the machine is in its active state — the field that picks the running icon set. */
    boolean isActive(TileEntity tile) {
        return Boolean.TRUE.equals(invoke(isActive, tile));
    }

    /** Sets the machine's active state. On a client this is a field write; the texture packet is not sent. */
    void setActive(TileEntity tile, boolean active) {
        invoke(setActive, tile, Boolean.valueOf(active));
    }

    /** Delivers one custom-data byte to the machine, the way the block-event packet would. */
    void onValueUpdate(Object metaTileEntity, byte value) {
        invoke(onValueUpdate, metaTileEntity, Byte.valueOf(value));
    }

    /** Asks the machine to re-register its overlay at its own position and facing. */
    void onTextureUpdate(Object metaTileEntity) {
        invoke(onTextureUpdate, metaTileEntity);
    }

    /**
     * Writes one private boolean on a machine, the way the client that owns it would.
     *
     * <p>
     * Needed for exactly one thing: the rotor hatch answers "is a rotor fitted" from a plain field when it is not
     * the server, and that field is written by nothing else reachable here. A missing field is raised rather than
     * skipped, because a rotor hatch whose flag cannot be set would draw the empty shell and look finished — and
     * the caller turns the failure into a line in the debug drawer.
     * </p>
     */
    void setBooleanField(Object metaTileEntity, String fieldName, boolean value) {
        writeBoolean(resolveBooleanField(metaTileEntity.getClass(), fieldName), metaTileEntity, value);
    }

    private static Field resolveBooleanField(Class<?> type, String name) {
        String key = type.getName() + '#' + name;
        Field cached = booleanFields.get(key);
        if (cached != null) return cached;
        Field found = findField(type, name);
        if (found == null) throw new IllegalStateException(name + " is not declared on " + type.getName());
        found.setAccessible(true);
        booleanFields.put(key, found);
        return found;
    }

    /** Walks up from the concrete class: the field may be declared on a superclass of the meta tile entity. */
    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException missing) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static void writeBoolean(Field field, Object target, boolean value) {
        try {
            field.set(target, Boolean.valueOf(value));
        } catch (IllegalAccessException | RuntimeException notWritable) {
            throw new IllegalStateException(field + " could not be written", notWritable);
        }
    }

    /**
     * The overlays the table currently holds for one cell, or {@code null} when it holds none.
     *
     * <p>
     * Read back through the same public entry point GregTech's block renderer uses, with the snapshot world passed
     * directly: {@code RenderOverlay.get} resolves a {@code World} argument itself, so this reaches the exact cache
     * entry the registration wrote to, and answers the one question the picture cannot.
     * </p>
     */
    Object overlayAt(World world, int x, int y, int z) {
        return invoke(overlayAt, null, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
    }

    /** Drops the overlay table of one world. Refuses a non-remote world itself; never touches any other world. */
    void unregisterWorld(World world) {
        invoke(unregisterWorld, null, world);
    }

    private static Object invoke(Method method, Object target, Object... arguments) {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException reflectionFailure) {
            Throwable cause = reflectionFailure.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(method + " failed", cause);
        } catch (IllegalAccessException reflectionFailure) {
            throw new IllegalStateException(method + " is not accessible", reflectionFailure);
        }
    }

    @Override
    public String toString() {
        return "GtRotorOverlayAccess[" + tileContract.getName() + ", " + metaTileContract.getName() + "]";
    }
}
