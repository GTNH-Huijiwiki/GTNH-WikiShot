package dev.wikishot.client.module;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import net.minecraft.item.ItemStack;

import dev.wikishot.WikiShot;

/**
 * Runs a GregTech multiblock's own structure piece over the world it already stands in.
 *
 * <p>
 * A running GregTech or TecTech multiblock is not simply its stopped structure plus an effect. Several machines
 * replace part of themselves with air when their native renderer takes over, because the renderer draws that part
 * instead — the Forge of Gods' rings and the Nano Forge's tier 4 render assembly both work this way. Building the
 * stopped structure and then adding the effect carrier on top would draw both copies at once: a solid ring of
 * casings with a rotating ring of light inside it.
 * </p>
 *
 * <p>
 * The machines do the replacement themselves, and they do it with one call each:
 * </p>
 *
 * <pre>
 * MTEForgeOfGods.destroyFirstRing()  = buildPiece("first_ring_air",  null, false, 63, 14, -59)
 * MTEForgeOfGods.destroySecondRing() = buildPiece("second_ring_air", null, false, 55, 11, -67)
 * MTEForgeOfGods.destroyThirdRing()  = buildPiece("third_ring_air",  null, false, 47, 13, -76)
 * MTENanoForge.destroyRenderStruct() = buildPiece("tier4airrender",  null, false, 20, 50,   0)
 * </pre>
 *
 * <p>
 * So this class calls that same method with those same arguments. {@code buildPiece} is {@code protected final} on
 * {@code MTEEnhancedMultiBlockBase} and is reached by reflection, which is the one place in the multiblock module
 * that goes past a public member. The alternative is worse in every direction: a hand-written coordinate table
 * would be a second, silently drifting copy of a structure definition the mod already owns, and clearing a
 * bounding box or matching blocks by appearance would delete parts of the machine that the running state keeps —
 * the beam shaft, the lenses, the central assembly.
 * </p>
 *
 * <p>
 * {@code buildPiece} itself is a thin wrapper — it resolves the machine's own structure definition, world,
 * extended facing and controller coordinates and calls {@code IStructureDefinition.buildOrHints} — so nothing
 * about which block goes where is decided here. The piece name and the three offsets are the machine's; the
 * structure definition behind them is the machine's; the placement is StructureLib's.
 * </p>
 *
 * <p>
 * Everything is optional. A missing class, a renamed method or a changed signature disables every running effect
 * that needs a structure replacement, with one log line naming what was missing, and leaves the stopped-machine
 * preview working.
 * </p>
 */
final class NativeStructurePieceAccess {

    static final String ENHANCED_MULTIBLOCK_BASE_CLASS = "gregtech.api.metatileentity.implementations."
        + "MTEEnhancedMultiBlockBase";

    private static volatile Resolved resolved;

    private NativeStructurePieceAccess() {}

    /**
     * Applies one named structure piece at the given offsets, with no trigger and no hint mode.
     *
     * <p>
     * The three offsets are the piece's own {@code (a, b, c)} placement arguments, in the machine's structure
     * space; StructureLib maps them through the controller's extended facing. They are copied verbatim from the
     * machine's own call site, which is the only place they are ever correct.
     * </p>
     *
     * @return {@code true} when the piece ran, {@code false} when the integration is unavailable
     */
    static boolean buildPiece(Object controller, String pieceName, int offsetA, int offsetB, int offsetC) {
        Resolved current = resolve();
        if (current == null || controller == null || pieceName == null) return false;
        if (!current.owner.isInstance(controller)) {
            GtMultiblockAccess.logOnce(
                "structure-piece-owner",
                "Controller is not an MTEEnhancedMultiBlockBase, so its structure pieces cannot be applied: "
                    + "class={}",
                controller.getClass()
                    .getName());
            return false;
        }
        try {
            current.buildPiece.invoke(
                controller,
                pieceName,
                (ItemStack) null,
                Boolean.FALSE,
                Integer.valueOf(offsetA),
                Integer.valueOf(offsetB),
                Integer.valueOf(offsetC));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new IllegalStateException(
                "buildPiece(\"" + pieceName
                    + "\", null, false, "
                    + offsetA
                    + ", "
                    + offsetB
                    + ", "
                    + offsetC
                    + ") failed: "
                    + GtMultiblockAccess.unwrap(failure),
                GtMultiblockAccess.unwrap(failure));
        }
    }

    static boolean available() {
        return resolve() != null;
    }

    static String unavailableReason() {
        Resolved current = resolved;
        if (current == null) {
            resolve();
            current = resolved;
        }
        if (current == null) return "not resolved";
        return current.usable ? "" : current.reason;
    }

    private static Resolved resolve() {
        Resolved current = resolved;
        if (current != null) return current.usable ? current : null;
        synchronized (NativeStructurePieceAccess.class) {
            if (resolved == null) resolved = Resolved.create();
            return resolved.usable ? resolved : null;
        }
    }

    private static final class Resolved {

        private final boolean usable;
        private final String reason;
        private final Class<?> owner;
        private final Method buildPiece;

        private Resolved(boolean usable, String reason, Class<?> owner, Method buildPiece) {
            this.usable = usable;
            this.reason = reason;
            this.owner = owner;
            this.buildPiece = buildPiece;
        }

        private static Resolved create() {
            try {
                Class<?> owner = Class
                    .forName(ENHANCED_MULTIBLOCK_BASE_CLASS, false, NativeStructurePieceAccess.class.getClassLoader());
                Method buildPiece = owner.getDeclaredMethod(
                    "buildPiece",
                    String.class,
                    ItemStack.class,
                    boolean.class,
                    int.class,
                    int.class,
                    int.class);
                if (buildPiece.getReturnType() != boolean.class || Modifier.isStatic(buildPiece.getModifiers())) {
                    return unusable("buildPiece has an unexpected shape");
                }
                buildPiece.setAccessible(true);
                WikiShot.LOG.info(
                    "Native structure piece access enabled: module={}, class={}, method=buildPiece",
                    GtMultiblockModule.ID,
                    ENHANCED_MULTIBLOCK_BASE_CLASS);
                return new Resolved(true, "", owner, buildPiece);
            } catch (ClassNotFoundException absent) {
                return unusable(ENHANCED_MULTIBLOCK_BASE_CLASS + " is not loadable");
            } catch (NoSuchMethodException | RuntimeException | LinkageError failure) {
                return unusable(
                    failure.getClass()
                        .getSimpleName() + ": "
                        + failure.getMessage());
            }
        }

        private static Resolved unusable(String reason) {
            WikiShot.LOG.info(
                "Native structure piece access unavailable; running effects that replace structure blocks are "
                    + "disabled: module={}, reason={}",
                GtMultiblockModule.ID,
                reason);
            return new Resolved(false, reason, null, null);
        }
    }
}
