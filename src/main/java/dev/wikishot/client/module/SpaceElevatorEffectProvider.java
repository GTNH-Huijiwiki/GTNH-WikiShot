package dev.wikishot.client.module;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * The Space Elevator's cable and climber, drawn by GTNH-Intergalactic's own {@code RenderSpaceElevatorCable}.
 *
 * <p>
 * The effect carrier here is unusual and convenient: it is a <em>structure</em> block. The elevator's cable is
 * {@code GregTechAPI.sSpaceElevatorCable}, an ordinary {@code ITileEntityProvider}, and the entire visual — the
 * shader-drawn cable column and the climber model above it — belongs to the
 * {@code TileEntitySpaceElevatorCable} that block creates for itself. Placing the block is therefore already the
 * native lifecycle: WikiShot never constructs the TileEntity and never touches the cable model or shader.
 * </p>
 *
 * <p>
 * The controller deliberately hides this in NEI. {@code onPreviewStructureComplete} calls
 * {@code setShouldRender(false)} on every cable so a structure preview shows the machine rather than a cable
 * leaving the screen, and the renderer returns immediately when {@code shouldRender()} is false. This module
 * wants the opposite, so {@code SE:shouldRender} is part of the frozen state.
 * </p>
 *
 * <p>
 * Two verified details drive the composition. The renderer places the climber at
 * {@code y + 0.5 + climberHeight + (teY >= 50 ? 50 : 100)}, so the climber is at least fifty blocks above the
 * cable block whatever we do; and {@code TileEntitySpaceElevatorCable.getRenderBoundingBox()} returns
 * {@code INFINITE_EXTENT_AABB}, which is unusable as a camera hint. The block therefore sits at y=64 to pin the
 * offset at the smaller of the two values, and the framing below is an explicit finite box instead of the
 * native infinite one.
 * </p>
 */
final class SpaceElevatorEffectProvider implements MultiblockEffectProvider {

    private static final String SUBJECT_ID = "space_elevator/active";
    /** At or above 50 the renderer uses the +50 climber offset rather than +100. */
    private static final int ORIGIN_Y = 64;
    private static final float FROZEN_CLIMBER_HEIGHT = 0.0F;
    private static final float FROZEN_CLIMBER_ROTATION = 45.0F;
    private static final double FRAME_HALF_WIDTH = 6.0D;
    private static final double FRAME_TOP = 60.0D;

    private final MultiblockEffectDescriptor descriptor = new MultiblockEffectDescriptor(
        SUBJECT_ID,
        "space_elevator-active",
        "Space Elevator (running)",
        "太空电梯 · 运行特效",
        "gtnhintergalactic",
        "gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator",
        GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS,
        "gtnhintergalactic.render.RenderSpaceElevatorCable",
        Arrays.asList("space elevator", "elevator", "cable", "climber", "太空电梯", "缆绳", "升降舱"),
        Arrays.asList("multiblock", "effect", "gregtech"));

    @Override
    public MultiblockEffectDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public String unavailableReason() {
        Block cable = cableBlock();
        if (cable == null) {
            return "GregTechAPI." + GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_BLOCK_FIELD + " is not available";
        }
        // GTNH-Intergalactic registers a placeholder block instead of the real cable when Galacticraft is absent,
        // and the placeholder has no TileEntity and no renderer.
        if (!GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_BLOCK_CLASS.equals(
            cable.getClass()
                .getName())) {
            return "The registered cable block is " + GtNativeEffectAccess.blockClassName(cable)
                + ", not the Galacticraft-backed "
                + GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_BLOCK_CLASS;
        }
        if (!GtNativeEffectAccess.classPresent(GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS)) {
            return GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS + " is not loadable";
        }
        return null;
    }

    @Override
    public BlockScene buildScene(PreviewActivationHarness harness) {
        harness.stage(PreviewActivationHarness.STAGE_RESOLVE_NATIVE);
        Block cable = cableBlock();
        if (cable == null) throw new IllegalStateException(unavailableReason());
        Boolean cableRendering = GtNativeEffectAccess
            .nestedBoolean("gtnhintergalactic.config.IGConfig", "spaceElevator", "isCableRenderingEnabled");
        if (Boolean.FALSE.equals(cableRendering)) {
            // Not fatal: the scene is still correct, the native renderer simply refuses to draw it.
            harness.note("IGConfig.spaceElevator.isCableRenderingEnabled=false, the native renderer will draw nothing");
        } else if (cableRendering == null) {
            harness.note("IGConfig.spaceElevator.isCableRenderingEnabled could not be read");
        }

        harness.stage(PreviewActivationHarness.STAGE_PLACE_EFFECT_BLOCK);
        BlockPosition origin = new BlockPosition(0, ORIGIN_Y, 0);
        TileEntity carrier = harness.place(origin.x, origin.y, origin.z, cable, 0);

        harness.stage(PreviewActivationHarness.STAGE_DISCOVER_EFFECT_CARRIER);
        if (carrier == null) {
            throw new IllegalStateException(
                "Placing " + GtNativeEffectAccess.blockClassName(cable) + " created no TileEntity");
        }
        if (!GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS.equals(
            carrier.getClass()
                .getName())) {
            throw new IllegalStateException(
                "Cable block created " + carrier.getClass()
                    .getName() + " instead of " + GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS);
        }

        harness.stage(PreviewActivationHarness.STAGE_FREEZE);
        harness.freeze(carrier, runningState());

        return harness.build(
            origin,
            origin,
            new Bounds3d(
                -FRAME_HALF_WIDTH,
                -1.0D,
                -FRAME_HALF_WIDTH,
                FRAME_HALF_WIDTH + 1.0D,
                FRAME_TOP,
                FRAME_HALF_WIDTH + 1.0D),
            descriptor.rendererClassName());
    }

    /**
     * The cable's own NBT contract, verified against {@code TileEntitySpaceElevatorCable.readFromNBT}.
     *
     * <p>
     * Shared with {@link SpaceElevatorRunningEffect}, which applies the same compound to the cables the formal
     * module's structure build already placed. One running state, written once, so the lab subject and the
     * machine preview cannot drift apart.
     * </p>
     *
     * <p>
     * Both movement flags are false, which is what freezes the frame: the climber's pose is fully described by
     * {@code SE:height} and {@code SE:rotation}, and the animation enum the TileEntity also holds only matters
     * while it ticks — and nothing here ever ticks.
     * </p>
     */
    static NBTTagCompound runningState() {
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setBoolean("SE:shouldRender", true);
        nbt.setFloat("SE:height", FROZEN_CLIMBER_HEIGHT);
        nbt.setFloat("SE:rotation", FROZEN_CLIMBER_ROTATION);
        nbt.setBoolean("SE:verticalMovement", false);
        nbt.setBoolean("SE:rotationMovement", false);
        nbt.setBoolean("SE:verticalDirection", true);
        nbt.setBoolean("SE:rotationDirection", true);
        nbt.setInteger("SE:waitTime", 0);
        return nbt;
    }

    private static Block cableBlock() {
        return GtNativeEffectAccess
            .block(GtNativeEffectAccess.GREGTECH_API_CLASS, GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_BLOCK_FIELD);
    }
}
