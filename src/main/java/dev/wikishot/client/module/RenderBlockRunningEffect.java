package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.selection.BlockPosition;

/**
 * Machines whose running visual is one render block placed at a fixed offset from the controller, drawn by that
 * block's own TileEntity renderer. Starting a recipe removes nothing from the structure, so the whole running state is
 * where the block goes and what its TileEntity is told.
 *
 * <p>
 * Offsets, block fields and NBT keys were read from GregTech 5.09.54.277. The values a recipe would supply are fixed
 * here, because there is no recipe in a preview.
 * </p>
 */
final class RenderBlockRunningEffect implements MultiblockRunningEffect {

    /** Where the machine puts its render block, relative to the controller. */
    private interface Offset {

        int[] from(PreviewStructureFacing facing);
    }

    private final String id;
    private final String controllerClass;
    private final String rendererClass;
    private final String blockOwner;
    private final String blockField;
    private final String tileClass;
    private final Offset offset;
    /** Half the side of the box the renderer draws in. */
    private final double radius;
    private final Consumer<NBTTagCompound> state;

    private RenderBlockRunningEffect(String id, String controllerClass, String rendererClass, String blockOwner,
        String blockField, String tileClass, Offset offset, double radius, Consumer<NBTTagCompound> state) {
        this.id = id;
        this.controllerClass = controllerClass;
        this.rendererClass = rendererClass;
        this.blockOwner = blockOwner;
        this.blockField = blockField;
        this.tileClass = tileClass;
        this.offset = offset;
        this.radius = radius;
        this.state = state;
    }

    static List<MultiblockRunningEffect> all() {
        return Arrays.asList(eyeOfHarmony(), blackHole(), wormhole(), antimatter());
    }

    /**
     * {@code MTEEyeOfHarmony.createRenderBlock}. The star's size and the number of planets come from the recipe, so the
     * TileEntity keeps its own defaults; its renderer picks the planets, which {@link RenderClock} makes repeatable.
     */
    private static RenderBlockRunningEffect eyeOfHarmony() {
        return new RenderBlockRunningEffect(
            "eye_of_harmony",
            "tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony",
            "tectech.rendering.EOH.EOHTileEntitySR",
            "tectech.thing.casing.TTCasingsContainer",
            "eyeOfHarmonyRenderBlock",
            "tectech.thing.block.TileEntityEyeOfHarmony",
            facing -> along(facing.relativeBack, 16),
            13.0D,
            nbt -> {});
    }

    /** {@code MTEBlackHoleCompressor.createRenderBlock}: fully grown, stable, without the laser upgrade's beams. */
    private static RenderBlockRunningEffect blackHole() {
        return new RenderBlockRunningEffect(
            "black_hole",
            "gregtech.common.tileentities.machines.multi.compressor.MTEBlackHoleCompressor",
            "gregtech.common.render.BlackholeRenderer",
            "gregtech.api.GregTechAPI",
            "sBlackholeRender",
            "gregtech.common.tileentities.render.RenderingTileEntityBlackhole",
            facing -> {
                ForgeDirection back = facing.direction.getOpposite();
                return new int[] { 7 * back.offsetX, 11, 7 * back.offsetZ };
            },
            10.0D,
            nbt -> {
                nbt.setFloat("BLACKHOLESTABILITY", 1.0F);
                nbt.setBoolean("BLACKHOLESCALING", true);
                // Started long before any frame, so the growth animation is over.
                nbt.setLong("BLACKHOLESTART_TIME", 0L);
                nbt.setBoolean("BLACKHOLELASER_RENDER", false);
            });
    }

    /** {@code MTEWormholeGenerator.createRenderBlock}, at the largest radius the machine ever asks for. */
    private static RenderBlockRunningEffect wormhole() {
        return new RenderBlockRunningEffect(
            "wormhole",
            "gregtech.common.tileentities.machines.multi.MTEWormholeGenerator",
            "gregtech.common.render.WormholeRenderer",
            "gregtech.api.GregTechAPI",
            "sWormholeRender",
            "gregtech.common.tileentities.render.RenderingTileEntityWormhole",
            facing -> along(facing.relativeBack, 3),
            2.0D,
            nbt -> {
                nbt.setInteger("dimIndex", 0);
                nbt.setDouble("targetRadius", 2.999D / Math.sqrt(3.0D));
            });
    }

    /**
     * {@code AntimatterForge.updateAntimatterRender}. The core grows with the stored antimatter as
     * {@code amount^0.17}; 5 stands for a forge holding some tens of thousands of litres.
     */
    private static RenderBlockRunningEffect antimatter() {
        return new RenderBlockRunningEffect(
            "antimatter",
            "goodgenerator.blocks.tileEntity.AntimatterForge",
            "goodgenerator.client.render.AntimatterRenderer",
            "goodgenerator.loader.Loaders",
            "antimatterRenderBlock",
            "goodgenerator.blocks.tileEntity.render.TileAntimatter",
            facing -> along(facing.relativeBack, 16),
            8.0D,
            nbt -> {
                nbt.setFloat("coreScale", 5.0F);
                nbt.setFloat("coreScaleSnapshot", 5.0F);
                nbt.setLong("currentTime", 0L);
                nbt.setFloat("spikeFactor", 0.01F);
                nbt.setBoolean("protomatterRender", false);
            });
    }

    private static int[] along(ForgeDirection direction, int distance) {
        return new int[] { distance * direction.offsetX, distance * direction.offsetY, distance * direction.offsetZ };
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String controllerClassName() {
        return controllerClass;
    }

    @Override
    public String rendererClassName() {
        return rendererClass;
    }

    @Override
    public String unavailableReason() {
        if (renderBlock() == null) return blockOwner + "." + blockField + " is not available";
        if (!GtNativeEffectAccess.classPresent(tileClass)) return tileClass + " is not loadable";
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
            "the machine only creates its render block while a recipe runs; this effect places the same block at the "
                + "same offset");
        BlockPosition controller = installation.controllerPosition();
        int[] delta = offset.from(facing);
        int x = controller.x + delta[0];
        int y = controller.y + delta[1];
        int z = controller.z + delta[2];
        installation.clear(x, y, z);
        TileEntity carrier = installation.place(x, y, z, renderBlock(), 0);

        installation.stage(MultiblockEffectInstallation.STAGE_DISCOVER_CARRIER);
        if (carrier == null || !tileClass.equals(
            carrier.getClass()
                .getName())) {
            throw new IllegalStateException("The render block did not create " + tileClass);
        }

        installation.stage(MultiblockEffectInstallation.STAGE_APPLY_EFFECT_STATE);
        NBTTagCompound overrides = new NBTTagCompound();
        state.accept(overrides);
        installation.applyState(carrier, overrides, false);
        installation.declareRenderBounds(
            x - radius,
            y - radius,
            z - radius,
            x + radius + 1.0D,
            y + radius + 1.0D,
            z + radius + 1.0D);
    }

    private Block renderBlock() {
        return GtNativeEffectAccess.block(blockOwner, blockField);
    }
}
