package dev.wikishot.client.module;

import java.util.Locale;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * The tier 4 Nano Forge, running: core, rings and shield, drawn by GregTech's own {@code NanoForgeRenderer}.
 *
 * <p>
 * The Nano Forge is the clearest example of why a running preview cannot be the stopped structure with an effect
 * added on top. Its tier 4 structure exists in two forms, and the machine swaps between them itself, verified in
 * {@code gregtech-5.09.54.91.jar}:
 * </p>
 *
 * <ul>
 * <li>{@code MTENanoForge.construct} builds {@code tier4base} at {@code (20, 33, 0)} and {@code tier4render} at
 * {@code (20, 50, 0)} whenever the trigger stack size is 4 or more. That is the stopped machine, and it is what
 * the driver has already built when this runs.</li>
 * <li>{@code checkMachine} ends with {@code if (!renderActive && mSpecialTier >= 4 && !renderDisabled) {
 * destroyRenderStruct(); renderActive = true; }}, and {@code destroyRenderStruct()} is exactly
 * {@code buildPiece("tier4airrender", null, false, 20, 50, 0)}. That is the running machine.</li>
 * </ul>
 *
 * <p>
 * So this effect performs that one swap and nothing else. The {@code tier4airrender} piece is the machine's own
 * description of what the running tier 4 assembly looks like — the parts the renderer takes over become air, the
 * parts it does not keep their blocks, and the {@code GregTechAPI.nanoForgeRender} carrier stays where it was.
 * Nothing is cleared by bounding box and nothing is matched by appearance.
 * </p>
 *
 * <p>
 * The frozen running state is one {@code NANOFORGE_RUNNING}/{@code NANOFORGE_TIMER} pair and a core tint read from
 * the machine's own {@code Materials.Eternity.mRGBa}, which is the tier 4 nanite
 * {@code MTENanoForge.onPreviewConstruct} selects by default. The carrier is one of the few TileEntities that
 * advances itself while being drawn — {@code renderNanoForge} moves its timer on every frame — so it is registered
 * for per-frame restoration. Without a recipe the tint field is zero, and a faithful still of a <em>running</em>
 * machine needs the running value.
 * </p>
 */
final class NanoForgeRunningEffect implements MultiblockRunningEffect {

    static final String CONTROLLER_CLASS = "gregtech.common.tileentities.machines.multi.MTENanoForge";
    static final String RENDERER_CLASS = "gregtech.common.render.NanoForgeRenderer";

    /** {@code MTENanoForge.destroyRenderStruct()}, verbatim: piece name and the three placement offsets. */
    static final String PIECE_TIER4_AIR_RENDER = "tier4airrender";
    static final int TIER4_RENDER_A = 20;
    static final int TIER4_RENDER_B = 50;
    static final int TIER4_RENDER_C = 0;

    /** {@code construct} only builds the tier 4 assembly at a trigger stack size of four or more. */
    static final int MINIMUM_VARIANT = 4;

    /**
     * Seconds of simulated run time. {@code renderCore} scales the core by {@code clamp(timer / 25, 0.05, 2)}, so
     * this is past the twenty-five second warm-up and well short of the seventy-five second full-chaos point: a
     * fully formed core with the rings already at speed.
     */
    private static final float FROZEN_TIMER_SECONDS = 40.0F;
    /** The tier 4 nanite, matching {@code MTENanoForge.onPreviewConstruct}'s default branch. */
    static final String TIER4_NANITE_MATERIAL = "Eternity";
    /** {@code RenderingTileEntityNanoForge} declares a ten-block render bounding box on every axis. */
    static final double NATIVE_RENDER_RADIUS = 10.0D;

    @Override
    public String id() {
        return "nano_forge";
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
    public boolean supports(int triggerStackSize) {
        return triggerStackSize >= MINIMUM_VARIANT;
    }

    @Override
    public String unavailableReason() {
        if (GtNativeEffectAccess
            .block(GtNativeEffectAccess.GREGTECH_API_CLASS, GtNativeEffectAccess.NANO_FORGE_RENDER_BLOCK_FIELD)
            == null) {
            return "GregTechAPI." + GtNativeEffectAccess.NANO_FORGE_RENDER_BLOCK_FIELD + " is not available";
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.NANO_FORGE_TILE_CLASS)) {
            return GtNativeEffectAccess.NANO_FORGE_TILE_CLASS + " is not loadable";
        }
        if (!NativeStructurePieceAccess.available()) {
            return "the machine's own structure pieces cannot be applied: "
                + NativeStructurePieceAccess.unavailableReason();
        }
        return null;
    }

    @Override
    public void install(MultiblockEffectInstallation installation) {
        installation.stage(MultiblockEffectInstallation.STAGE_RESOLVE_EFFECT);
        String unavailable = unavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);
        int variant = installation.parameters().triggerStackSize;
        if (variant < MINIMUM_VARIANT) {
            throw new IllegalStateException(
                "The Nano Forge only has a running effect from structure variant " + MINIMUM_VARIANT
                    + " upwards, because construct() only builds the tier 4 render assembly there; this preview is "
                    + "at variant "
                    + variant);
        }
        short[] rgba = GtNativeEffectAccess.materialRgba(TIER4_NANITE_MATERIAL);
        if (rgba == null) {
            installation.note(
                "Materials." + TIER4_NANITE_MATERIAL + ".mRGBa unavailable, core tint frozen to the machine default");
        } else {
            installation.note(
                String.format(
                    Locale.ROOT,
                    "core tint from Materials.%s.mRGBa = (%d,%d,%d)",
                    TIER4_NANITE_MATERIAL,
                    rgba[0],
                    rgba[1],
                    rgba[2]));
        }

        installation.stage(MultiblockEffectInstallation.STAGE_HIDE_STRUCTURE);
        installation.noteCompatibilityAdapter(
            "MTENanoForge.destroyRenderStruct() is private and only reachable from a checkMachine run that needs a "
                + "nanite, a recipe and a server tick; this effect calls the machine's own buildPiece with the "
                + "identical piece name and offsets");
        int hidden = installation.buildPiece(PIECE_TIER4_AIR_RENDER, TIER4_RENDER_A, TIER4_RENDER_B, TIER4_RENDER_C);
        installation.note("tier4render replaced by tier4airrender, blocks removed: " + hidden);

        installation.stage(MultiblockEffectInstallation.STAGE_DISCOVER_CARRIER);
        Map<BlockPosition, TileEntity> carriers = installation
            .tileEntitiesOfClass(GtNativeEffectAccess.NANO_FORGE_TILE_CLASS);
        if (carriers.isEmpty()) {
            throw new IllegalStateException(
                "After applying " + PIECE_TIER4_AIR_RENDER
                    + " the structure contains no "
                    + GtNativeEffectAccess.NANO_FORGE_TILE_CLASS
                    + "; the running tier 4 assembly is supposed to keep its render block");
        }

        installation.stage(MultiblockEffectInstallation.STAGE_APPLY_EFFECT_STATE);
        BlockPosition anchor = null;
        for (Map.Entry<BlockPosition, TileEntity> carrier : carriers.entrySet()) {
            // renderNanoForge advances this TileEntity's own timer on every frame it draws, so it has to be
            // restored before each one or two exports at identical settings would not match.
            installation.applyState(carrier.getValue(), runningState(rgba), true);
            if (anchor == null) anchor = carrier.getKey();
        }

        double radius = NATIVE_RENDER_RADIUS;
        installation.declareRenderBounds(
            anchor.x - radius,
            anchor.y - radius,
            anchor.z - radius,
            anchor.x + radius + 1.0D,
            anchor.y + radius + 1.0D,
            anchor.z + radius + 1.0D);
    }

    /**
     * Verified against {@code RenderingTileEntityNanoForge.readFromNBT}.
     *
     * <p>
     * The tint keys are written only when a colour was read, so a client without the material leaves the machine's
     * own default in place instead of forcing it to black.
     * </p>
     */
    static NBTTagCompound runningState(short[] rgba) {
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setBoolean("NANOFORGE_RUNNING", true);
        nbt.setFloat("NANOFORGE_TIMER", FROZEN_TIMER_SECONDS);
        if (rgba != null) {
            nbt.setFloat("NANOFORGE_RED", rgba[0] / 255.0F);
            nbt.setFloat("NANOFORGE_GREEN", rgba[1] / 255.0F);
            nbt.setFloat("NANOFORGE_BLUE", rgba[2] / 255.0F);
        }
        return nbt;
    }
}
