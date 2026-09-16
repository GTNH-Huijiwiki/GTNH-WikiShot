package dev.wikishot.client.module;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.selection.BlockPosition;

/**
 * Turns the Extreme Entity Crusher's nine diamond spikes the right way up, exactly as the machine does.
 *
 * <h2>What the machine does to itself</h2>
 *
 * <p>
 * Read out of {@code kubatech.tileentity.gregtech.multiblock.MTEExtremeEntityCrusher} in the
 * {@code gregtech-5.09.54.91.jar} this pack loads. The structure definition places the spikes face down:
 * </p>
 *
 * <pre>
 * 's' -&gt; ofBlock(Block.getBlockFromName("ExtraUtilities:spike_base_diamond"), 0)
 * </pre>
 *
 * <p>
 * and {@code checkMachine} turns them over at the very end, after the shape, the casing count, the maintenance
 * hatch, the energy hatch, the glass tier and the output check have all passed:
 * </p>
 *
 * <pre>
 *
 * private void rotateSpikes() {
 *     ChunkCoordinates coords = getBaseMetaTileEntity().getCoords();
 *     World world = getBaseMetaTileEntity().getWorld();
 *     ExtendedFacing facing = getExtendedFacing();
 *     int meta = facing.getRelativeUpInWorld()
 *         .ordinal();
 *     int[] offset = { 0, -1, 0 };
 *     int[] out = { 0, 0, 0 };
 *     for (int i = -1; i &lt; 2; i++) {
 *         offset[0] = i;
 *         for (int j = 1; j &lt; 4; j++) {
 *             offset[2] = j;
 *             facing.getWorldOffset(offset, out);
 *             world.setBlockMetadataWithNotify(
 *                 coords.posX + out[0],
 *                 coords.posY + out[1],
 *                 coords.posZ + out[2],
 *                 meta,
 *                 3);
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>
 * Nine positions, one layer above the controller, and the metadata is the frame's own "up". Extra Utilities reads
 * {@code side = meta % 6} and collapses that face to a point, so metadata 0 is a downward spike whose flat base
 * plate is the top of its cell, and {@code ForgeDirection.UP.ordinal() == 1} is the upright one.
 * </p>
 *
 * <h2>Why this adapter exists at all</h2>
 *
 * <p>
 * {@code checkMachine} needs hatches, a casing count and an error-free structure list that a picture has no
 * reason to provide, and WikiShot never ticks a machine — see {@link MultiblockFormedStateAdapter}. So the one
 * step is reached directly: the machine's own {@code rotateSpikes()} is invoked when it can be reached, and its
 * three-line body is reproduced from public API when it cannot.
 * </p>
 *
 * <h2>What keeps it narrow</h2>
 *
 * <ul>
 * <li>It is registered against this controller class alone.</li>
 * <li>It resolves its nine targets through the machine's own {@code ExtendedFacing.getWorldOffset}, not a
 * coordinate table, so it follows the structure wherever the frame points.</li>
 * <li>Every one of those nine must already hold {@code ExtraUtilities:spike_base_diamond}. Anything else and the
 * whole adjustment is abandoned and reported — it never rewrites a block it did not identify first.</li>
 * <li>It writes metadata only, only at those nine positions, and verifies afterwards that the world changed at
 * exactly those nine. A native call that did anything wider is rolled back.</li>
 * <li>It is not a global rule about spikes. A diamond spike in a region capture, in another multiblock, or
 * anywhere else is never seen by this code.</li>
 * </ul>
 */
final class EntityCrusherSpikeAdapter implements MultiblockFormedStateAdapter {

    static final String CONTROLLER_CLASS = "kubatech.tileentity.gregtech.multiblock.MTEExtremeEntityCrusher";
    static final String SPIKE_BLOCK_NAME = "ExtraUtilities:spike_base_diamond";
    /** {@code rotateSpikes()} writes exactly this many, and a different count means the shape is not what we think. */
    static final int EXPECTED_SPIKES = 9;

    /** The loop bounds in {@code rotateSpikes()}: {@code for (i = -1; i < 2; i++) for (j = 1; j < 4; j++)}. */
    static final int FIRST_A = -1;
    static final int LAST_A = 1;
    static final int FIRST_C = 1;
    static final int LAST_C = 3;
    /** The {@code b} the loop holds constant: one layer above the controller. */
    static final int OFFSET_B = -1;

    private static final String NATIVE_METHOD = "rotateSpikes";

    @Override
    public String id() {
        return "entity_crusher_spikes";
    }

    @Override
    public String controllerClassName() {
        return CONTROLLER_CLASS;
    }

    @Override
    public Outcome apply(Context context) {
        Block spike = Block.getBlockFromName(SPIKE_BLOCK_NAME);
        if (spike == null) {
            // The structure element is ofBlock(...) only when Extra Utilities is loaded, and isAir() otherwise,
            // so there is nothing to turn over and nothing is wrong.
            return Outcome.skipped(id(), SPIKE_BLOCK_NAME + " is not registered");
        }

        List<BlockPosition> targets = targets(context);
        if (targets == null) {
            return Outcome.skipped(id(), "the machine's structure frame could not resolve its own offsets");
        }

        int found = 0;
        Map<BlockPosition, String> before = new LinkedHashMap<>();
        for (BlockPosition position : targets) {
            if (context.world.getBlock(position.x, position.y, position.z) == spike) found++;
            before.put(position, MultiblockFormedStateAdapter.Describe.blockAt(context.world, position));
        }
        String basis = NATIVE_METHOD + "() at " + MultiblockFormedStateAdapter.Describe.positions(targets);
        if (found != EXPECTED_SPIKES) {
            // Refusing is the point. The nine positions come from the machine's own arithmetic, so a different
            // count means the structure is not the one this compatibility was written against, and rewriting
            // metadata blind would corrupt whatever is actually standing there.
            return Outcome
                .refused(id(), found, EXPECTED_SPIKES, basis, "expected " + EXPECTED_SPIKES + " " + SPIKE_BLOCK_NAME);
        }

        int upright = MultiblockFormedStateAdapter.Describe.orDefault(context.facing.relativeUp)
            .ordinal();
        Map<BlockPosition, Integer> worldBefore = snapshot(context.world);
        String how = invokeNative(context);
        if (how == null) {
            for (BlockPosition position : targets) {
                context.world.setBlockMetadataWithNotify(position.x, position.y, position.z, upright, 3);
            }
            how = NATIVE_METHOD + "() unavailable, reproduced from public API";
        }

        String deviation = deviation(context.world, worldBefore, targets, spike, upright);
        if (deviation != null) {
            restore(context.world, worldBefore);
            return Outcome.refused(id(), found, EXPECTED_SPIKES, basis + "; " + how, deviation);
        }

        Map<BlockPosition, String> after = new LinkedHashMap<>();
        for (BlockPosition position : targets) {
            after.put(position, MultiblockFormedStateAdapter.Describe.blockAt(context.world, position));
        }
        return Outcome.applied(id(), EXPECTED_SPIKES, basis + "; " + how, before, after);
    }

    /**
     * The nine positions, resolved the way {@code rotateSpikes()} resolves them.
     *
     * <p>
     * Structure-local {@code (a, -1, c)} through the machine's own {@code ExtendedFacing}, then offset by the
     * controller's coordinates. No coordinate table: rotate the machine and these follow.
     * </p>
     */
    private static List<BlockPosition> targets(Context context) {
        List<BlockPosition> positions = new ArrayList<>();
        for (int a = FIRST_A; a <= LAST_A; a++) {
            for (int c = FIRST_C; c <= LAST_C; c++) {
                int[] offset = context.facing.worldOffset(a, OFFSET_B, c);
                if (offset == null) return null;
                positions.add(
                    new BlockPosition(
                        context.controllerPosition.x + offset[0],
                        context.controllerPosition.y + offset[1],
                        context.controllerPosition.z + offset[2]));
            }
        }
        return positions;
    }

    /**
     * Calls the machine's own {@code rotateSpikes()}.
     *
     * <p>
     * Private, so it is reached the same way the module reaches {@code buildPiece}: by name, with the result
     * verified rather than trusted. Returning {@code null} simply means the caller should reproduce it instead.
     * </p>
     */
    private static String invokeNative(Context context) {
        if (context.controller == null) return null;
        try {
            Method rotate = context.controller.getClass()
                .getDeclaredMethod(NATIVE_METHOD);
            if (rotate.getReturnType() != void.class || rotate.getParameterTypes().length != 0) return null;
            rotate.setAccessible(true);
            rotate.invoke(context.controller);
            return NATIVE_METHOD + "() invoked on the controller";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Checks that the world changed at the nine targets and nowhere else.
     *
     * @return a readable description of the first problem, or {@code null} when the change was exactly right
     */
    private static String deviation(MultiblockPreviewWorld world, Map<BlockPosition, Integer> before,
        List<BlockPosition> targets, Block spike, int upright) {
        for (BlockPosition position : targets) {
            if (world.getBlock(position.x, position.y, position.z) != spike) {
                return "a target stopped being a spike at " + position;
            }
            if (world.getBlockMetadata(position.x, position.y, position.z) != upright) {
                return "a target did not reach metadata " + upright + " at " + position;
            }
        }
        for (Map.Entry<BlockPosition, Integer> entry : before.entrySet()) {
            if (targets.contains(entry.getKey())) continue;
            BlockPosition position = entry.getKey();
            if (world.getBlockMetadata(position.x, position.y, position.z) != entry.getValue()
                .intValue()) {
                return "metadata changed outside the nine spikes, at " + position;
            }
        }
        if (world.placedBlocks()
            .size() != before.size()) {
            return "the block count changed from " + before.size()
                + " to "
                + world.placedBlocks()
                    .size();
        }
        return null;
    }

    private static Map<BlockPosition, Integer> snapshot(MultiblockPreviewWorld world) {
        Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
        for (BlockPosition position : world.placedBlocks()
            .keySet()) {
            metadata.put(position, Integer.valueOf(world.metadataOf(position)));
        }
        return metadata;
    }

    private static void restore(MultiblockPreviewWorld world, Map<BlockPosition, Integer> metadata) {
        for (Map.Entry<BlockPosition, Integer> entry : metadata.entrySet()) {
            BlockPosition position = entry.getKey();
            world.setBlockMetadataWithNotify(
                position.x,
                position.y,
                position.z,
                entry.getValue()
                    .intValue(),
                3);
        }
    }

    /** Only used by the offline regression, to state the upright metadata without repeating the derivation. */
    static int uprightMetadata(ForgeDirection relativeUp) {
        return MultiblockFormedStateAdapter.Describe.orDefault(relativeUp)
            .ordinal();
    }
}
