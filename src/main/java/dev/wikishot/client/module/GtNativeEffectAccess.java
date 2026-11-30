package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.block.Block;

import dev.wikishot.WikiShot;

/**
 * The only place in WikiShot that reaches GregTech, TecTech or GTNH-Intergalactic by name.
 *
 * <p>
 * WikiShot has no compile-time dependency on the pack's machine mods and must keep working when they are absent,
 * so the effect blocks are resolved at runtime. Everything resolved here is a mod's own <em>public static</em>
 * API field — {@code GregTechAPI.nanoForgeRender} and friends are how the mods themselves reach these blocks —
 * so this is name lookup, not private-field surgery. Nothing writes; nothing bypasses an accessor that exists.
 * </p>
 *
 * <p>
 * Everything is optional by construction. A missing class, a missing field or a field of the wrong type produces
 * a null and a single log line naming the exact class and field, which the calling provider turns into a
 * readable "subject unavailable" reason. No lookup here can prevent the mod from loading or the GUI from opening.
 * </p>
 *
 * <p>
 * Class and field names are matched against GregTech 5.09.54.91 as shipped in GT New Horizons 2.9.0-beta-1. They
 * are version-coupled by nature; the failure mode of a rename is a disabled subject with a precise log line, and
 * that is the reason this is the only file that has to be revisited when the pack moves.
 * </p>
 */
final class GtNativeEffectAccess {

    /** {@code gtnhintergalactic.block.BlockSpaceElevatorCable}, or a stub when Galacticraft is absent. */
    static final String SPACE_ELEVATOR_CABLE_BLOCK_FIELD = "sSpaceElevatorCable";
    static final String NANO_FORGE_RENDER_BLOCK_FIELD = "nanoForgeRender";
    static final String FORGE_OF_GODS_RENDER_BLOCK_FIELD = "forgeOfGodsRenderBlock";
    static final String EYE_OF_HARMONY_RENDER_BLOCK_FIELD = "eyeOfHarmonyRenderBlock";

    static final String GREGTECH_API_CLASS = "gregtech.api.GregTechAPI";
    static final String TECTECH_CASINGS_CLASS = "tectech.thing.casing.TTCasingsContainer";
    static final String MATERIALS_CLASS = "gregtech.api.enums.Materials";

    static final String SPACE_ELEVATOR_CABLE_TILE_CLASS = "gtnhintergalactic.tile.TileEntitySpaceElevatorCable";
    static final String SPACE_ELEVATOR_CABLE_BLOCK_CLASS = "gtnhintergalactic.block.BlockSpaceElevatorCable";
    static final String NANO_FORGE_TILE_CLASS = "gregtech.common.tileentities.render.RenderingTileEntityNanoForge";
    static final String FORGE_OF_GODS_TILE_CLASS = "tectech.thing.block.TileEntityForgeOfGods";
    static final String EYE_OF_HARMONY_TILE_CLASS = "tectech.thing.block.TileEntityEyeOfHarmony";

    private static final Map<String, Boolean> LOGGED = new ConcurrentHashMap<>();

    private GtNativeEffectAccess() {}

    /**
     * Reads a mod's public static {@link Block} field.
     *
     * @return the block, or {@code null} when the class, the field or the type does not match
     */
    static Block block(String className, String fieldName) {
        Object value = staticField(className, fieldName);
        if (value == null) return null;
        if (!(value instanceof Block)) {
            logOnce(
                className + "#" + fieldName + ":type",
                "Native effect field is not a Block: class={}, field={}, actual={}",
                className,
                fieldName,
                value.getClass()
                    .getName());
            return null;
        }
        return (Block) value;
    }

    /** True when the named class is loadable, used to report which link of an effect chain is missing. */
    static boolean classPresent(String className) {
        return resolve(className) != null;
    }

    /**
     * Reads a boolean from a nested public static configuration field, for diagnostics only.
     *
     * <p>
     * GTNH-Intergalactic gates its cable renderer on {@code IGConfig.spaceElevator.isCableRenderingEnabled}. When
     * that is off the native renderer returns immediately and the preview is empty through no fault of WikiShot,
     * so the value is worth reporting rather than guessing at.
     * </p>
     *
     * @return the value, or {@code null} when it cannot be read
     */
    static Boolean nestedBoolean(String className, String holderFieldName, String booleanFieldName) {
        Object holder = staticField(className, holderFieldName);
        if (holder == null) return null;
        try {
            Field field = holder.getClass()
                .getField(booleanFieldName);
            Object value = field.get(holder);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            logOnce(
                className + "#" + holderFieldName + "." + booleanFieldName,
                "Native effect configuration flag unavailable: class={}, field={}.{}",
                className,
                holderFieldName,
                booleanFieldName,
                failure);
            return null;
        }
    }

    /**
     * Reads {@code Materials.<name>.mRGBa}, the per-material colour GregTech itself tints the effect with.
     *
     * <p>
     * The nano forge's core tint is not a constant: the machine copies it from the nanite material of the recipe
     * it is running. Reading the same public field the machine reads is what makes a frozen preview show the
     * colour the running machine would actually show, instead of one WikiShot invented.
     * </p>
     *
     * @return four shorts in 0..255 as {@code {r, g, b, a}}, or {@code null} when unavailable
     */
    static short[] materialRgba(String materialFieldName) {
        Object material = staticField(MATERIALS_CLASS, materialFieldName);
        if (material == null) return null;
        try {
            Object value = material.getClass()
                .getField("mRGBa")
                .get(material);
            if (!(value instanceof short[])) return null;
            short[] rgba = (short[]) value;
            return rgba.length >= 3 ? rgba : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            logOnce(
                MATERIALS_CLASS + "#" + materialFieldName + ".mRGBa",
                "Native material colour unavailable: class={}, field={}.mRGBa",
                MATERIALS_CLASS,
                materialFieldName,
                failure);
            return null;
        }
    }

    /** Simple class name of a resolved block, or a marker, for log lines and unavailability reasons. */
    static String blockClassName(Block block) {
        return block == null ? "<unresolved>"
            : block.getClass()
                .getName();
    }

    private static Object staticField(String className, String fieldName) {
        Class<?> owner = resolve(className);
        if (owner == null) return null;
        try {
            Field field = owner.getField(fieldName);
            if (!Modifier.isStatic(field.getModifiers())) {
                logOnce(
                    className + "#" + fieldName + ":static",
                    "Native effect field is not static: class={}, field={}",
                    className,
                    fieldName);
                return null;
            }
            return field.get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            logOnce(
                className + "#" + fieldName,
                "Native effect field unavailable: class={}, field={}",
                className,
                fieldName,
                failure);
            return null;
        }
    }

    private static Class<?> resolve(String className) {
        try {
            return Class.forName(className, false, GtNativeEffectAccess.class.getClassLoader());
        } catch (ClassNotFoundException | RuntimeException | LinkageError failure) {
            logOnce(className, "Native effect class unavailable: class={}", className);
            return null;
        }
    }

    private static void logOnce(String key, String message, Object... arguments) {
        if (LOGGED.putIfAbsent(key, Boolean.TRUE) != null) return;
        WikiShot.LOG.info(message, arguments);
    }
}
