package dev.wikishot.client.module;

import net.minecraftforge.common.util.ForgeDirection;

/**
 * The one orientation the structure and every running effect must agree on.
 *
 * <p>
 * A GregTech multiblock has two facings that are easy to confuse. {@code IGregTechTileEntity.getFrontFacing()} is
 * the block's own front, and it is what {@link MultiblockConstructionDriver} writes when it places the
 * controller. {@code IAlignment.getExtendedFacing()} is the structure frame — direction plus rotation plus flip —
 * and it is what StructureLib actually builds against: {@code buildPiece} passes it straight to
 * {@code IStructureDefinition.buildOrHints}, so every structure piece's {@code (a, b, c)} offsets are resolved
 * through it and nothing else.
 * </p>
 *
 * <p>
 * The two are kept in sync by GregTech, not by WikiShot: {@code BaseMetaTileEntity.setFrontFacing} calls
 * {@code mMetaTileEntity.onFacingChange()}, and {@code MTEEnhancedMultiBlockBase.onFacingChange()} is
 * {@code toolSetDirection(getBaseMetaTileEntity().getFrontFacing())}. So writing the front facing is enough, and
 * the extended facing is the authoritative reading of it.
 * </p>
 *
 * <p>
 * This class exists so there is exactly one place that reading happens. Everything an effect derives from
 * orientation — where the effect carrier goes, which structure pieces hide the parts the renderer takes over,
 * what the framing box encloses, which positions are restored each frame, and the rotation written into the
 * carrier's own NBT — comes from the same instance. Two independent readings is how a preview ends up with its
 * structure in one frame and its effect a quarter turn away from it.
 * </p>
 */
final class PreviewStructureFacing {

    /** {@code getExtendedFacing().getDirection()}: the structure frame's facing. */
    final ForgeDirection direction;
    /** {@code getExtendedFacing().getRelativeBackInWorld()}: where a machine puts things behind itself. */
    final ForgeDirection relativeBack;
    /** {@code getExtendedFacing().getRelativeUpInWorld()}: which way is up in the structure frame. */
    final ForgeDirection relativeUp;
    /** {@code getExtendedFacing().getRotation()}, kept opaque — it is only ever handed back to a mod. */
    final Object rotation;
    /** False when the machine could not be asked and the driver's own placement facing was used instead. */
    final boolean fromMachine;
    /** The machine's own {@code ExtendedFacing}, kept so structure-local offsets are resolved by StructureLib. */
    private final Object extendedFacing;

    private PreviewStructureFacing(ForgeDirection direction, ForgeDirection relativeBack, ForgeDirection relativeUp,
        Object rotation, boolean fromMachine, Object extendedFacing) {
        this.direction = direction;
        this.relativeBack = relativeBack;
        this.relativeUp = relativeUp;
        this.rotation = rotation;
        this.fromMachine = fromMachine;
        this.extendedFacing = extendedFacing;
    }

    /**
     * Resolves a structure-local {@code (a, b, c)} offset into a world delta, through StructureLib itself.
     *
     * <p>
     * This is {@code ExtendedFacing.getWorldOffset(int[], int[])}, the same call a machine makes when it wants to
     * reach one of its own structure cells by hand. Using it rather than a locally derived basis matters: the
     * frame carries a rotation and a flip as well as a direction, and only StructureLib knows how all three
     * compose.
     * </p>
     *
     * @return the world-space delta, or {@code null} when the machine's facing could not be read at all, which a
     *         caller must treat as "do not touch anything" rather than substituting a guess
     */
    int[] worldOffset(int a, int b, int c) {
        if (extendedFacing == null) return null;
        try {
            int[] result = new int[3];
            extendedFacing.getClass()
                .getMethod("getWorldOffset", int[].class, int[].class)
                .invoke(extendedFacing, new int[] { a, b, c }, result);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            GtMultiblockAccess.logOnce(
                "preview-structure-offset",
                "ExtendedFacing.getWorldOffset is unavailable, so structure-local offsets cannot be resolved: "
                    + "reason={}",
                String.valueOf(GtMultiblockAccess.unwrap(failure)));
            return null;
        }
    }

    /**
     * Reads the machine's own structure frame.
     *
     * @param controller   the live {@code IMetaTileEntity} the structure was built with
     * @param placedFacing the facing the driver wrote when it placed the controller, used only when the machine
     *                     cannot be asked; it is the same value {@code onFacingChange} would have derived the
     *                     extended facing from, so the fallback stays in the same frame as the structure
     */
    static PreviewStructureFacing of(Object controller, ForgeDirection placedFacing) {
        if (controller != null) {
            try {
                Object extended = controller.getClass()
                    .getMethod("getExtendedFacing")
                    .invoke(controller);
                if (extended != null) {
                    Object direction = extended.getClass()
                        .getMethod("getDirection")
                        .invoke(extended);
                    Object back = extended.getClass()
                        .getMethod("getRelativeBackInWorld")
                        .invoke(extended);
                    Object rotation = extended.getClass()
                        .getMethod("getRotation")
                        .invoke(extended);
                    Object up = extended.getClass()
                        .getMethod("getRelativeUpInWorld")
                        .invoke(extended);
                    if (direction instanceof ForgeDirection && back instanceof ForgeDirection) {
                        return new PreviewStructureFacing(
                            (ForgeDirection) direction,
                            (ForgeDirection) back,
                            up instanceof ForgeDirection ? (ForgeDirection) up : ForgeDirection.UP,
                            rotation,
                            true,
                            extended);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                GtMultiblockAccess.logOnce(
                    "preview-structure-facing",
                    "Machine extended facing unavailable; running effects will use the facing the driver placed "
                        + "the controller with: reason={}",
                    String.valueOf(GtMultiblockAccess.unwrap(failure)));
            }
        }
        return new PreviewStructureFacing(
            placedFacing,
            placedFacing.getOpposite(),
            ForgeDirection.UP,
            null,
            false,
            null);
    }

    @Override
    public String toString() {
        return "direction=" + direction
            + ", relativeBack="
            + relativeBack
            + ", relativeUp="
            + relativeUp
            + ", fromMachine="
            + fromMachine;
    }
}
