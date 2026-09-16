package dev.wikishot.client.module;

import java.lang.reflect.Field;

import net.minecraft.tileentity.TileEntity;

import dev.wikishot.WikiShot;

/**
 * The three runtime fields of a 1.7.10 {@code TileEntityBeacon} that decide whether a beam is drawn.
 *
 * <p>
 * Everything here is reached by name, and the names are tried in more than one spelling on purpose. A 1.7.10
 * workspace and a reobfuscated 1.7.10 jar do not agree on them: a field MCP has a name for is compiled as
 * {@code isComplete} and reobfuscated to {@code field_146015_k}, while an unmapped one keeps its SRG name in
 * both. Asking for every spelling and checking the type is what makes the same class work in either.
 * </p>
 *
 * <p>
 * Only three fields are touched, and each is one the vanilla renderer already reads:
 * </p>
 *
 * <ul>
 * <li>{@code isComplete} / {@code field_146015_k} ({@code boolean}) — the gate. {@code func_146002_i} returns
 * {@code 0.0F} without it and the renderer draws nothing. It is runtime-only: neither NBT method carries it.</li>
 * <li>{@code field_146014_j} ({@code float}) — the beam scale. It also sets the beam's reach, which is
 * {@code 256.0F * scale}, so leaving it to advance would give a different picture on every frame.</li>
 * <li>{@code field_146016_i} ({@code long}) — the last total world time this beacon advanced at. Pinning it to
 * the scene's fixed time makes the decay branch of {@code func_146002_i} unreachable, so the scale stays put.</li>
 * </ul>
 *
 * <p>
 * If any of them cannot be found the whole capability reports itself unavailable and the parameter is hidden
 * rather than guessed at.
 * </p>
 */
final class VanillaBeaconAccess {

    private static final String[] IS_COMPLETE_NAMES = { "isComplete", "field_146015_k" };
    private static final String[] BEAM_SCALE_NAMES = { "field_146014_j", "beamScale" };
    private static final String[] LAST_TICK_NAMES = { "field_146016_i", "lastTick" };

    private static volatile VanillaBeaconAccess resolved;
    private static volatile boolean attempted;
    private static String unavailableReason = "";

    private final Class<?> beaconClass;
    private final Field isComplete;
    private final Field beamScale;
    private final Field lastTick;

    private VanillaBeaconAccess(Class<?> beaconClass, Field isComplete, Field beamScale, Field lastTick) {
        this.beaconClass = beaconClass;
        this.isComplete = isComplete;
        this.beamScale = beamScale;
        this.lastTick = lastTick;
    }

    /**
     * The access object, or {@code null} when this client's beacon does not carry the fields the beam needs.
     *
     * <p>
     * Vanilla is always present, so the usual answer is a working instance; {@code null} means a coremod or a
     * future mapping moved them, and the honest response to that is to offer nothing.
     * </p>
     */
    static VanillaBeaconAccess resolved() {
        VanillaBeaconAccess access = resolved;
        if (access != null || attempted) return access;
        synchronized (VanillaBeaconAccess.class) {
            if (resolved == null && !attempted) {
                attempted = true;
                VanillaBeaconAccess created = create();
                if (created == null) {
                    WikiShot.LOG.warn(
                        "Vanilla beacon beam unavailable: module={}, reason={}",
                        GtMultiblockModule.ID,
                        unavailableReason);
                }
                resolved = created;
            }
            return resolved;
        }
    }

    /** Why beams cannot be switched on, or {@code ""} when they can. */
    static String unavailableReason() {
        return resolved() == null ? unavailableReason : "";
    }

    private static VanillaBeaconAccess create() {
        Class<?> beaconClass;
        try {
            beaconClass = Class.forName("net.minecraft.tileentity.TileEntityBeacon");
        } catch (ClassNotFoundException | LinkageError missing) {
            unavailableReason = "TileEntityBeacon not found: " + missing;
            return null;
        }
        Field isComplete = find(beaconClass, IS_COMPLETE_NAMES, boolean.class);
        if (isComplete == null) {
            unavailableReason = "no boolean isComplete field on TileEntityBeacon";
            return null;
        }
        Field beamScale = find(beaconClass, BEAM_SCALE_NAMES, float.class);
        if (beamScale == null) {
            unavailableReason = "no float beam scale field on TileEntityBeacon";
            return null;
        }
        Field lastTick = find(beaconClass, LAST_TICK_NAMES, long.class);
        if (lastTick == null) {
            unavailableReason = "no long last-tick field on TileEntityBeacon";
            return null;
        }
        return new VanillaBeaconAccess(beaconClass, isComplete, beamScale, lastTick);
    }

    private static Field find(Class<?> owner, String[] names, Class<?> type) {
        for (String name : names) {
            try {
                Field field = owner.getDeclaredField(name);
                if (field.getType() != type) continue;
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException | SecurityException | LinkageError notThisOne) {
                continue;
            }
        }
        return null;
    }

    /** Whether this TileEntity is the vanilla beacon the beam renderer is bound to. */
    boolean isBeacon(TileEntity tileEntity) {
        return tileEntity != null && beaconClass.isInstance(tileEntity);
    }

    /**
     * Freezes one beacon in the state a working one is drawn with.
     *
     * <p>
     * Nothing here starts an effect, a recipe or a tick, and nothing depends on a player: it writes the three
     * fields the renderer reads and stops. Because the scale is pinned at its clamp and the last-tick field at the
     * scene's fixed time, calling this repeatedly — once per frame is fine — leaves the same values every time.
     * </p>
     *
     * @return true when the beacon was written, false when it was not a beacon or a field refused
     */
    boolean activate(TileEntity tileEntity, float scale, long totalWorldTime) {
        if (!isBeacon(tileEntity)) return false;
        try {
            isComplete.setBoolean(tileEntity, true);
            lastTick.setLong(tileEntity, totalWorldTime);
            beamScale.setFloat(tileEntity, scale);
            return true;
        } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn(
                "Vanilla beacon beam could not be frozen: module={}, stage=activate, class={}, pos=({},{},{}), "
                    + "reason={}",
                GtMultiblockModule.ID,
                tileEntity.getClass()
                    .getName(),
                Integer.valueOf(tileEntity.xCoord),
                Integer.valueOf(tileEntity.yCoord),
                Integer.valueOf(tileEntity.zCoord),
                String.valueOf(failure.getMessage()));
            return false;
        }
    }

    /**
     * Returns one beacon to the state a freshly loaded one is in, which is the state the beam off switch means:
     * not complete, so the renderer's scale stays at zero and nothing is drawn.
     */
    boolean deactivate(TileEntity tileEntity) {
        if (!isBeacon(tileEntity)) return false;
        try {
            isComplete.setBoolean(tileEntity, false);
            beamScale.setFloat(tileEntity, 0.0F);
            lastTick.setLong(tileEntity, 0L);
            return true;
        } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn(
                "Vanilla beacon beam could not be reset: module={}, stage=deactivate, class={}, pos=({},{},{}), "
                    + "reason={}",
                GtMultiblockModule.ID,
                tileEntity.getClass()
                    .getName(),
                Integer.valueOf(tileEntity.xCoord),
                Integer.valueOf(tileEntity.yCoord),
                Integer.valueOf(tileEntity.zCoord),
                String.valueOf(failure.getMessage()));
            return false;
        }
    }
}
