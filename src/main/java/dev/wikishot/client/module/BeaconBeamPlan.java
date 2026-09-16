package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import dev.wikishot.selection.BlockPosition;

/**
 * Where a built structure's vanilla beacons are, and which of them the structure itself would hide.
 *
 * <p>
 * Free of Minecraft and GregTech types on purpose, exactly like {@link GtHeatingCoilPlan}: positions, flags and
 * counts go in, positions and counts come out, and the numbers the feature depends on live in one place where
 * they can be checked without a client.
 * </p>
 *
 * <p>
 * The numbers are not guesses. In the 1.7.10 jar actually loaded by this pack:
 * </p>
 *
 * <ul>
 * <li>{@code TileEntityBeaconRenderer.func_147500_a} starts with {@code float f = tileEntity.func_146002_i();}
 * and wraps the whole beam in {@code if (f > 0.0F)}. No beam is drawn at zero.</li>
 * <li>{@code TileEntityBeacon.func_146002_i} returns {@code 0.0F} immediately when the runtime-only
 * {@code isComplete} flag ({@code field_146015_k}) is false, and otherwise advances the runtime beam scale
 * {@code field_146014_j} by {@code 0.025F} per call, decaying it by {@code dt / 40.0F} whenever more than one
 * tick of {@code getTotalWorldTime()} has passed since {@code field_146016_i}.</li>
 * <li>{@code isComplete} is written by exactly one place, the private {@code func_146003_y}, which needs a
 * pyramid of iron, gold, emerald or diamond blocks under an open sky. A preview world has no tick to run it and
 * a machine has no pyramid, so it stays false. It is not in NBT either: {@code readFromNBT} only restores
 * {@code Primary}, {@code Secondary} and {@code Levels}, which is why {@code Levels} alone cannot light
 * anything.</li>
 * <li>The beam is drawn to {@code y + 256.0F * f} and its texture offset is a function of
 * {@code getTotalWorldTime() + partialTicks}, so both the world time and the scale have to be frozen.</li>
 * </ul>
 *
 * <p>
 * A beacon whose column is filled with opaque blocks by the structure itself is <em>not</em> special-cased here.
 * Marking it complete is what a working beacon is; whether the beam survives the depth test is the renderer's
 * business and follows the same rules it would in game. What this plan does is count those cases and say so, so
 * a beam that cannot be seen is reported instead of silently doing nothing.
 * </p>
 */
final class BeaconBeamPlan {

    /**
     * The beam scale the frozen scene pins. {@code func_146002_i} clamps at {@code 1.0F}, so pinning it here makes
     * every later call return the same value instead of ramping up by {@code 0.025F} per frame.
     */
    static final float FROZEN_BEAM_SCALE = 1.0F;
    /** How far a full-scale beam reaches above the beacon; documentation only, never part of the framing box. */
    static final int BEAM_REACH = 256;
    /**
     * The total world time renderers see for a beam-bearing scene.
     *
     * <p>
     * {@code TileEntityBeaconRenderer} scrolls the beam texture with {@code getTotalWorldTime() + partialTicks}.
     * A snapshot world inherits the live client world's total time, which keeps advancing, so two exports of the
     * same machine would scroll to different offsets. Pinning it here — for this scene only — is what makes the
     * phase a property of the settings rather than of the wall clock.
     * </p>
     */
    static final long FROZEN_TOTAL_WORLD_TIME = 0L;

    private static final BeaconBeamPlan EMPTY = new BeaconBeamPlan(new BlockPosition[0], new boolean[0], 0);

    private final BlockPosition[] positions;
    private final boolean[] blocked;
    private final int blockedCount;

    private BeaconBeamPlan(BlockPosition[] positions, boolean[] blocked, int blockedCount) {
        this.positions = positions;
        this.blocked = blocked;
        this.blockedCount = blockedCount;
    }

    static BeaconBeamPlan empty() {
        return EMPTY;
    }

    /**
     * Collects the beacons of one built structure.
     *
     * <p>
     * The arrays are parallel and come from the caller's own iteration order, which is stable for a stable build:
     * the same structure always produces the same plan, which is what makes the frozen scene reproducible.
     * </p>
     *
     * @param positions    every position the structure fills, in the caller's order
     * @param beaconFlags  whether the block at that position is a vanilla beacon
     * @param blockedFlags whether the structure puts an opaque block somewhere above that position
     */
    static BeaconBeamPlan scan(BlockPosition[] positions, boolean[] beaconFlags, boolean[] blockedFlags) {
        if (positions == null || beaconFlags == null || blockedFlags == null) return EMPTY;
        int count = Math.min(positions.length, Math.min(beaconFlags.length, blockedFlags.length));
        List<BlockPosition> kept = new ArrayList<>();
        List<Boolean> keptBlocked = new ArrayList<>();
        int blockedTotal = 0;
        for (int index = 0; index < count; index++) {
            if (!beaconFlags[index]) continue;
            BlockPosition position = positions[index];
            if (position == null) continue;
            boolean isBlocked = blockedFlags[index];
            if (isBlocked) blockedTotal++;
            kept.add(position);
            keptBlocked.add(Boolean.valueOf(isBlocked));
        }
        if (kept.isEmpty()) return EMPTY;
        boolean[] blocked = new boolean[keptBlocked.size()];
        for (int index = 0; index < blocked.length; index++) {
            blocked[index] = keptBlocked.get(index)
                .booleanValue();
        }
        return new BeaconBeamPlan(kept.toArray(new BlockPosition[kept.size()]), blocked, blockedTotal);
    }

    /** Whether this structure has anything a beam could be drawn for. */
    boolean supported() {
        return positions.length > 0;
    }

    int size() {
        return positions.length;
    }

    BlockPosition position(int index) {
        return positions[index];
    }

    /** Whether the structure itself fills the column above this beacon with opaque blocks. */
    boolean blocked(int index) {
        return blocked[index];
    }

    /** Beacons whose beam the structure's own blocks would hide. */
    int blockedCount() {
        return blockedCount;
    }

    /** Beacons with a clear column above them, which is what the user should expect to actually see. */
    int lightableCount() {
        return positions.length - blockedCount;
    }

    /** Read-only summary for the debug drawer. */
    List<String> describe() {
        if (!supported()) return Collections.emptyList();
        List<String> lines = new ArrayList<>();
        lines.add(
            "Beacon beams: count=" + positions.length
                + ", scale="
                + FROZEN_BEAM_SCALE
                + ", worldTime="
                + FROZEN_TOTAL_WORLD_TIME
                + ", reach="
                + BEAM_REACH
                + " (not framed)");
        if (blockedCount > 0) {
            lines.add(
                "Beacon beams: " + blockedCount
                    + " of "
                    + positions.length
                    + " are covered by the structure and stay hidden by the vanilla depth test");
        }
        return Collections.unmodifiableList(lines);
    }

    @Override
    public String toString() {
        return "beacons=" + positions.length + " blocked=" + blockedCount + " at=" + Arrays.toString(positions);
    }
}
