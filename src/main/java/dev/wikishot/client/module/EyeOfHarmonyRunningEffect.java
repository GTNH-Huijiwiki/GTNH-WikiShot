package dev.wikishot.client.module;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * The Eye of Harmony, running a recipe: space shell, star and orbiting planets, drawn by TecTech's own
 * {@code EOHTileEntitySR}.
 *
 * <p>
 * {@code MTEEyeOfHarmony.createRenderBlock} (read at GregTech 5.09.54.277) removes nothing from the structure. It
 * places {@code TTCasingsContainer.eyeOfHarmonyRenderBlock} sixteen blocks behind the controller, in the hollow of
 * the ring, then gives the TileEntity the recipe's rocket tier, which is how many planets orbit, and a star size
 * that grows with the recipe's spacetime casing tier. There is no recipe here, so both keep the values the
 * TileEntity itself starts with. The renderer picks the planets at random the first time it draws them, so two
 * pictures of the same machine need not show the same ones.
 * </p>
 */
final class EyeOfHarmonyRunningEffect implements MultiblockRunningEffect {

    static final String CONTROLLER_CLASS = "tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony";
    static final String RENDERER_CLASS = "tectech.rendering.EOH.EOHTileEntitySR";

    /** {@code createRenderBlock}: this many blocks along the machine's relative back. */
    private static final int RENDER_OFFSET = 16;
    /** {@code TileEntityEyeOfHarmony.EOH_STAR_FIELD_RADIUS}, the radius of its render bounding box. */
    private static final double NATIVE_RENDER_RADIUS = 13.0D;

    @Override
    public String id() {
        return "eye_of_harmony";
    }

    @Override
    public String controllerClassName() {
        return CONTROLLER_CLASS;
    }

    @Override
    public String rendererClassName() {
        return RENDERER_CLASS;
    }

    @Override
    public String unavailableReason() {
        if (renderBlock() == null) {
            return "TTCasingsContainer." + GtNativeEffectAccess.EYE_OF_HARMONY_RENDER_BLOCK_FIELD + " is not available";
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.EYE_OF_HARMONY_TILE_CLASS)) {
            return GtNativeEffectAccess.EYE_OF_HARMONY_TILE_CLASS + " is not loadable";
        }
        return null;
    }

    @Override
    public void install(MultiblockEffectInstallation installation) {
        installation.stage(MultiblockEffectInstallation.STAGE_RESOLVE_EFFECT);
        String unavailable = unavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);

        installation.stage(MultiblockEffectInstallation.STAGE_PLACE_CARRIER);
        PreviewStructureFacing facing = installation.facing();
        installation.note("orientation: " + facing);
        installation.noteCompatibilityAdapter(
            "MTEEyeOfHarmony.createRenderBlock(recipe) is private and needs a running recipe; this effect places the "
                + "same render block at the same offset and keeps the TileEntity's own default star and tier");
        BlockPosition controller = installation.controllerPosition();
        int x = controller.x + RENDER_OFFSET * facing.relativeBack.offsetX;
        int y = controller.y + RENDER_OFFSET * facing.relativeBack.offsetY;
        int z = controller.z + RENDER_OFFSET * facing.relativeBack.offsetZ;
        installation.clear(x, y, z);
        TileEntity carrier = installation.place(x, y, z, renderBlock(), 0);

        installation.stage(MultiblockEffectInstallation.STAGE_DISCOVER_CARRIER);
        if (carrier == null || !GtNativeEffectAccess.EYE_OF_HARMONY_TILE_CLASS.equals(
            carrier.getClass()
                .getName())) {
            throw new IllegalStateException(
                "The Eye of Harmony render block did not create " + GtNativeEffectAccess.EYE_OF_HARMONY_TILE_CLASS);
        }

        installation.stage(MultiblockEffectInstallation.STAGE_APPLY_EFFECT_STATE);
        installation.applyState(carrier, new NBTTagCompound(), false);
        installation.declareRenderBounds(
            x - NATIVE_RENDER_RADIUS,
            y - NATIVE_RENDER_RADIUS,
            z - NATIVE_RENDER_RADIUS,
            x + NATIVE_RENDER_RADIUS + 1.0D,
            y + NATIVE_RENDER_RADIUS + 1.0D,
            z + NATIVE_RENDER_RADIUS + 1.0D);
    }

    private static Block renderBlock() {
        return GtNativeEffectAccess
            .block(GtNativeEffectAccess.TECTECH_CASINGS_CLASS, GtNativeEffectAccess.EYE_OF_HARMONY_RENDER_BLOCK_FIELD);
    }
}
