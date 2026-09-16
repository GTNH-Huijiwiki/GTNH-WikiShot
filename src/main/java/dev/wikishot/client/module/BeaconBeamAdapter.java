package dev.wikishot.client.module;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBeacon;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.selection.BlockPosition;

/**
 * Finds the vanilla beacons of one built structure and freezes, or unfreezes, the beam each of them is drawn with.
 *
 * <p>
 * The recognition rule is a block identity, not a machine list: anything the structure puts down that is
 * {@code Blocks.beacon} counts, whatever machine it belongs to and whatever the machine does with it. That is the
 * same test the game uses to decide a beacon's TileEntity exists, so a machine nobody has looked at yet is
 * handled the same way as one that was checked by hand.
 * </p>
 *
 * <p>
 * Nothing here builds, moves or recolours a block. The switch writes TileEntity fields and nothing else, which
 * means a machine turned on and off again has exactly the blocks, the metadata and the NBT it started with — and
 * the same cache key.
 * </p>
 */
final class BeaconBeamAdapter {

    private BeaconBeamAdapter() {}

    /**
     * Collects every beacon of a built structure and asks whether the structure hides each one.
     *
     * <p>
     * "Hidden" means an opaque block somewhere in the column above, which is the only honest answer to "why is
     * there no beam": the vanilla renderer depth tests the beam like any other geometry, so a covered beacon gets
     * a beam that cannot be seen. Those are still frozen — that is what a working beacon is — but they are counted
     * and reported instead of being quietly dropped or, worse, faked.
     * </p>
     *
     * @return a plan, possibly empty; never null
     */
    static BeaconBeamPlan plan(Map<BlockPosition, Block> blocks) {
        if (blocks == null || blocks.isEmpty()) return BeaconBeamPlan.empty();
        int maximumY = Integer.MIN_VALUE;
        for (BlockPosition position : blocks.keySet()) {
            if (position == null) continue;
            maximumY = Math.max(maximumY, position.y);
        }
        Set<BlockPosition> opaque = new HashSet<>();
        if (maximumY != Integer.MIN_VALUE) {
            for (Map.Entry<BlockPosition, Block> placed : blocks.entrySet()) {
                Block block = placed.getValue();
                if (block == null || !block.isOpaqueCube()) continue;
                opaque.add(placed.getKey());
            }
        }
        int size = blocks.size();
        BlockPosition[] positions = new BlockPosition[size];
        boolean[] beaconFlags = new boolean[size];
        boolean[] blockedFlags = new boolean[size];
        int index = 0;
        for (Map.Entry<BlockPosition, Block> placed : blocks.entrySet()) {
            BlockPosition position = placed.getKey();
            Block block = placed.getValue();
            positions[index] = position;
            beaconFlags[index] = block instanceof BlockBeacon;
            blockedFlags[index] = beaconFlags[index] && columnIsCovered(position, maximumY, opaque);
            index++;
        }
        return BeaconBeamPlan.scan(positions, beaconFlags, blockedFlags);
    }

    /** Collects beacons directly from an immutable scene without materialising a second map of a large region. */
    static BeaconBeamPlan plan(BlockScene scene) {
        if (scene == null) return BeaconBeamPlan.empty();
        List<BlockPosition> beacons = new java.util.ArrayList<>();
        List<Boolean> covered = new java.util.ArrayList<>();
        for (int x = scene.contentMinimumX(); x <= scene.contentMaximumX(); x++) {
            for (int y = scene.contentMinimumY(); y <= scene.contentMaximumY(); y++) {
                for (int z = scene.contentMinimumZ(); z <= scene.contentMaximumZ(); z++) {
                    if (!(scene.block(x, y, z) instanceof BlockBeacon)) continue;
                    BlockPosition position = new BlockPosition(x, y, z);
                    beacons.add(position);
                    boolean blocked = false;
                    for (int above = y + 1; above <= scene.contentMaximumY(); above++) {
                        Block block = scene.block(x, above, z);
                        if (block != null && block.isOpaqueCube()) {
                            blocked = true;
                            break;
                        }
                    }
                    covered.add(Boolean.valueOf(blocked));
                }
            }
        }
        BlockPosition[] positions = beacons.toArray(new BlockPosition[beacons.size()]);
        boolean[] beaconFlags = new boolean[positions.length];
        boolean[] blockedFlags = new boolean[positions.length];
        java.util.Arrays.fill(beaconFlags, true);
        for (int index = 0; index < blockedFlags.length; index++) {
            blockedFlags[index] = covered.get(index)
                .booleanValue();
        }
        return BeaconBeamPlan.scan(positions, beaconFlags, blockedFlags);
    }

    private static boolean columnIsCovered(BlockPosition beacon, int maximumY, Set<BlockPosition> opaque) {
        for (int y = beacon.y + 1; y <= maximumY; y++) {
            if (opaque.contains(new BlockPosition(beacon.x, y, beacon.z))) return true;
        }
        return false;
    }

    /** Why beams cannot be offered on this client, or {@code ""} when they can. */
    static String unavailableReason() {
        return VanillaBeaconAccess.unavailableReason();
    }

    /**
     * Freezes or unfreezes the beacons of one frame.
     *
     * <p>
     * Called before every frame, not once per build, because the vanilla renderer advances the beam scale while it
     * draws it. Re-applying before each frame is what makes a drag of the camera, a change of lighting and a
     * second export all see the same beacon, instead of one that has quietly grown between frames.
     * </p>
     *
     * @return how many beacons were written
     */
    static int apply(BeaconBeamPlan plan, BeaconBeamState state, List<TileEntity> tileEntities) {
        if (plan == null || state == null || !plan.supported() || tileEntities == null) return 0;
        VanillaBeaconAccess access = VanillaBeaconAccess.resolved();
        if (access == null) return 0;
        Set<BlockPosition> beacons = new HashSet<>();
        for (int index = 0; index < plan.size(); index++) {
            beacons.add(plan.position(index));
        }
        int written = 0;
        for (TileEntity tileEntity : tileEntities) {
            if (tileEntity == null) continue;
            BlockPosition position = new BlockPosition(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord);
            if (!beacons.contains(position)) continue;
            boolean changed = state == BeaconBeamState.ON
                ? access.activate(tileEntity, BeaconBeamPlan.FROZEN_BEAM_SCALE, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME)
                : access.deactivate(tileEntity);
            if (changed) written++;
        }
        return written;
    }
}
