package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.Locale;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * The tier 4 Nano Forge's core, rings and shield, drawn by GregTech's own {@code NanoForgeRenderer}.
 *
 * <p>
 * The effect carrier is {@code RenderingTileEntityNanoForge}, created by
 * {@code GregTechAPI.nanoForgeRender} — the block GregTech's own {@code tier4render} structure piece places
 * twenty blocks behind and thirty-three blocks above the controller. Placing that block is the native lifecycle
 * for the carrier, so nothing about the model, the shader or the animation is reimplemented here.
 * </p>
 *
 * <p>
 * Three verified facts shape the frozen state:
 * </p>
 *
 * <ul>
 * <li>The controller drives the effect from {@code onPostTick}, server side, from {@code mMaxProgresstime > 0}
 * and {@code System.currentTimeMillis()}. That is exactly what a still image cannot use, which is why
 * {@code NANOFORGE_RUNNING} and {@code NANOFORGE_TIMER} are frozen to fixed values instead.</li>
 * <li>{@code renderNanoForge} advances the TileEntity's own timer on every frame it draws. The scene therefore
 * re-applies this state before each frame; see {@link SyntheticBlockScene#prepareFrame}.</li>
 * <li>The core tint is not a constant. The machine copies it from the nanite material of the running recipe, so
 * it is read here from the same public {@code Materials.Eternity.mRGBa} the tier 4 machine reads. Without a
 * recipe the field is zero, and a faithful still of a <em>running</em> machine needs the running value.</li>
 * </ul>
 */
final class NanoForgeEffectProvider implements MultiblockEffectProvider {

    private static final String SUBJECT_ID = "nano_forge/t4_active";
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

    private final MultiblockEffectDescriptor descriptor = new MultiblockEffectDescriptor(
        SUBJECT_ID,
        "nano_forge-t4_active",
        "Nano Forge T4 (running)",
        "纳米锻炉 T4 · 运行特效",
        "gregtech",
        "gregtech.common.tileentities.machines.multi.MTENanoForge",
        GtNativeEffectAccess.NANO_FORGE_TILE_CLASS,
        "gregtech.common.render.NanoForgeRenderer",
        Arrays.asList("nano forge", "nanoforge", "tier 4", "t4", "纳米锻炉", "纳米"),
        Arrays.asList("multiblock", "effect", "gregtech"));

    @Override
    public MultiblockEffectDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public String unavailableReason() {
        if (renderBlock() == null) {
            return "GregTechAPI." + GtNativeEffectAccess.NANO_FORGE_RENDER_BLOCK_FIELD + " is not available";
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.NANO_FORGE_TILE_CLASS)) {
            return GtNativeEffectAccess.NANO_FORGE_TILE_CLASS + " is not loadable";
        }
        return null;
    }

    @Override
    public BlockScene buildScene(PreviewActivationHarness harness) {
        harness.stage(PreviewActivationHarness.STAGE_RESOLVE_NATIVE);
        Block renderBlock = renderBlock();
        if (renderBlock == null) throw new IllegalStateException(unavailableReason());
        short[] rgba = GtNativeEffectAccess.materialRgba(TIER4_NANITE_MATERIAL);
        if (rgba == null) {
            harness.note(
                "Materials." + TIER4_NANITE_MATERIAL + ".mRGBa unavailable, core tint frozen to the machine default");
        } else {
            harness.note(
                String.format(
                    Locale.ROOT,
                    "core tint from Materials.%s.mRGBa = (%d,%d,%d)",
                    TIER4_NANITE_MATERIAL,
                    rgba[0],
                    rgba[1],
                    rgba[2]));
        }

        harness.stage(PreviewActivationHarness.STAGE_PLACE_EFFECT_BLOCK);
        BlockPosition origin = new BlockPosition(0, 64, 0);
        TileEntity carrier = harness.place(origin.x, origin.y, origin.z, renderBlock, 0);

        harness.stage(PreviewActivationHarness.STAGE_DISCOVER_EFFECT_CARRIER);
        if (carrier == null) {
            throw new IllegalStateException(
                "Placing " + GtNativeEffectAccess.blockClassName(renderBlock) + " created no TileEntity");
        }
        if (!GtNativeEffectAccess.NANO_FORGE_TILE_CLASS.equals(
            carrier.getClass()
                .getName())) {
            throw new IllegalStateException(
                "Nano forge render block created " + carrier.getClass()
                    .getName() + " instead of " + GtNativeEffectAccess.NANO_FORGE_TILE_CLASS);
        }

        harness.stage(PreviewActivationHarness.STAGE_FREEZE);
        harness.freeze(carrier, runningState(rgba));

        return harness.build(
            origin,
            origin,
            new Bounds3d(
                -NATIVE_RENDER_RADIUS,
                -NATIVE_RENDER_RADIUS,
                -NATIVE_RENDER_RADIUS,
                NATIVE_RENDER_RADIUS + 1.0D,
                NATIVE_RENDER_RADIUS + 1.0D,
                NATIVE_RENDER_RADIUS + 1.0D),
            descriptor.rendererClassName());
    }

    /**
     * Verified against {@code RenderingTileEntityNanoForge.readFromNBT}.
     *
     * <p>
     * Shared with {@link NanoForgeRunningEffect}, which applies the same compound to the carrier the tier 4
     * structure itself placed, so the lab subject and the machine preview cannot drift apart.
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

    private static Block renderBlock() {
        return GtNativeEffectAccess
            .block(GtNativeEffectAccess.GREGTECH_API_CLASS, GtNativeEffectAccess.NANO_FORGE_RENDER_BLOCK_FIELD);
    }
}
