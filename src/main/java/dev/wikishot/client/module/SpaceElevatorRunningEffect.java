package dev.wikishot.client.module;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * The Space Elevator, running: its cables drawn, with the climber on them.
 *
 * <p>
 * This is the simplest of the three, because nothing has to be added or removed. The cable is
 * {@code GregTechAPI.sSpaceElevatorCable}, an ordinary structure block, and it is already part of the elevator's
 * {@code main} and {@code extended} pieces — so by the time this runs, the driver's {@code construct} has placed
 * the cables and each has built its own {@code TileEntitySpaceElevatorCable}. The entire visual, cable column and
 * climber alike, belongs to those TileEntities.
 * </p>
 *
 * <p>
 * What has to be undone is a deliberate suppression. {@code TileEntitySpaceElevator.checkMachine} and its
 * {@code onPreviewStructureComplete} both call {@code elevatorCable.setShouldRender(false)}, so that a structure
 * preview shows the machine instead of a cable leaving the top of the screen, and
 * {@code RenderSpaceElevatorCable} returns immediately when {@code shouldRender()} is false. The driver calls
 * that same preview hook, so the stopped preview is correct and this effect simply asks for the opposite by
 * writing {@code SE:shouldRender} through the cable's own NBT contract.
 * </p>
 *
 * <p>
 * Framing is an explicit override. {@code TileEntitySpaceElevatorCable.getRenderBoundingBox()} returns
 * {@code INFINITE_EXTENT_AABB}, which the driver correctly refuses as a camera hint, and the renderer places the
 * climber at {@code y + 0.5 + climberHeight + (teY >= 50 ? 50 : 100)} — at least fifty blocks above the cable
 * whatever anyone does. The preview origin sits at y=64, so the smaller of those two offsets applies and the box
 * below is sized for it.
 * </p>
 */
final class SpaceElevatorRunningEffect implements MultiblockRunningEffect {

    static final String CONTROLLER_CLASS = "gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator";
    static final String RENDERER_CLASS = "gtnhintergalactic.render.RenderSpaceElevatorCable";

    /** The renderer's smaller climber offset, which applies at any cable y at or above 50. */
    private static final double CLIMBER_OFFSET = 50.0D;
    /** Horizontal room for the climber model, which is wider than the cable it rides on. */
    private static final double FRAME_HALF_WIDTH = 6.0D;
    private static final double FRAME_HEADROOM = 10.0D;
    /** The climber is parked at the bottom of its travel; the pose is what the state is for, not the progress. */
    private static final float FROZEN_CLIMBER_HEIGHT = 0.0F;
    private static final float FROZEN_CLIMBER_ROTATION = 45.0F;

    @Override
    public String id() {
        return "space_elevator";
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
    public void install(MultiblockEffectInstallation installation) {
        installation.stage(MultiblockEffectInstallation.STAGE_RESOLVE_EFFECT);
        String unavailable = unavailableReason();
        if (unavailable != null) throw new IllegalStateException(unavailable);
        Boolean cableRendering = GtNativeEffectAccess
            .nestedBoolean("gtnhintergalactic.config.IGConfig", "spaceElevator", "isCableRenderingEnabled");
        if (Boolean.FALSE.equals(cableRendering)) {
            // Not fatal: the scene is still correct, the native renderer simply refuses to draw it.
            installation
                .note("IGConfig.spaceElevator.isCableRenderingEnabled=false, the native renderer will draw nothing");
        } else if (cableRendering == null) {
            installation.note("IGConfig.spaceElevator.isCableRenderingEnabled could not be read");
        }

        installation.stage(MultiblockEffectInstallation.STAGE_DISCOVER_CARRIER);
        Map<BlockPosition, TileEntity> cables = installation
            .tileEntitiesOfClass(GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS);
        if (cables.isEmpty()) {
            throw new IllegalStateException(
                "The built structure contains no " + GtNativeEffectAccess.SPACE_ELEVATOR_CABLE_TILE_CLASS
                    + "; the elevator's cable is part of its own structure, so an empty result means the "
                    + "structure did not build");
        }

        installation.stage(MultiblockEffectInstallation.STAGE_APPLY_EFFECT_STATE);
        int highestY = Integer.MIN_VALUE;
        BlockPosition top = null;
        for (Map.Entry<BlockPosition, TileEntity> cable : cables.entrySet()) {
            // The cable's own state is fully static once both movement flags are false, so nothing here advances
            // itself while being drawn and nothing needs restoring between frames.
            installation.applyState(cable.getValue(), runningState(), false);
            if (cable.getKey().y > highestY) {
                highestY = cable.getKey().y;
                top = cable.getKey();
            }
        }
        installation.note("cables rendered: " + cables.size());

        installation.declareRenderBounds(
            top.x - FRAME_HALF_WIDTH,
            top.y,
            top.z - FRAME_HALF_WIDTH,
            top.x + FRAME_HALF_WIDTH + 1.0D,
            top.y + CLIMBER_OFFSET + FRAME_HEADROOM,
            top.z + FRAME_HALF_WIDTH + 1.0D);
    }

    /**
     * The cable's own NBT contract, verified against {@code TileEntitySpaceElevatorCable.readFromNBT}.
     *
     * <p>
     * Both movement flags are false, which is what freezes the frame: the climber's pose is fully described by
     * {@code SE:height} and {@code SE:rotation}, and the animation enum the TileEntity also holds only matters
     * while it ticks — and nothing here ever ticks. Every cable in the structure gets this same compound, so the
     * column cannot show one climber moving and another standing still.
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
