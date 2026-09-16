package dev.wikishot.client.module;

import net.minecraft.block.Block;

/**
 * Counts and fingerprints what a structure build did to an isolated world.
 *
 * <p>
 * Two jobs, both needed by the construction driver and neither belonging in the world itself:
 * </p>
 *
 * <ul>
 * <li><b>A change flag.</b> StructureLib's survival build places a bounded amount per call and has to be driven in
 * a loop; the only honest termination signal is "the last call changed nothing". Without it the loop would either
 * stop early on a partially built machine or spin at its iteration cap.</li>
 * <li><b>A content fingerprint.</b> Deciding which values of a structure parameter actually produce different
 * structures is done by building at each value and comparing, so the comparison needs a cheap, order-independent
 * summary of the result rather than a second copy of the world.</li>
 * </ul>
 *
 * <p>
 * The fingerprint sums a per-cell mix instead of xor-ing it: a sum cannot cancel a pair of equal cells the way an
 * xor would, which matters because structures are full of repeated casings at mirrored positions.
 * </p>
 */
final class WorldMutationJournal {

    private final int blockWriteBudget;
    private int blockWrites;
    private int rejectedWrites;
    private int tileEntitiesCreated;
    private int tileEntityOverflows;
    private int ignoredWorldUpdates;
    private boolean changed;

    WorldMutationJournal(int blockWriteBudget) {
        this.blockWriteBudget = blockWriteBudget;
    }

    /**
     * @throws RegionBudgetExceededException when the build has written more cells than it is allowed to
     */
    void recordWrite() {
        if (++blockWrites > blockWriteBudget) {
            throw new RegionBudgetExceededException(
                "Structure build wrote more than " + blockWriteBudget + " blocks into the isolated preview world");
        }
        changed = true;
    }

    void recordRejectedWrite() {
        rejectedWrites++;
    }

    void recordTileEntity() {
        tileEntitiesCreated++;
    }

    /** A block asked for a TileEntity the world refused to build because the budget was already spent. */
    void recordTileEntityOverflow() {
        tileEntityOverflows++;
    }

    /** True when anything changed since the last call, and resets the flag. */
    boolean consumeChanged() {
        boolean value = changed;
        changed = false;
        return value;
    }

    int blockWrites() {
        return blockWrites;
    }

    int rejectedWrites() {
        return rejectedWrites;
    }

    int tileEntitiesCreated() {
        return tileEntitiesCreated;
    }

    int tileEntityOverflows() {
        return tileEntityOverflows;
    }

    /**
     * A block or TileEntity asked the world to schedule work, mark a chunk dirty or notify a neighbour.
     *
     * <p>
     * A static preview never runs any of it, so these are dropped rather than queued. They are counted because
     * the count is the honest measure of how much live behaviour a structure wanted and did not get: a machine
     * whose appearance depended on a scheduled update would show a large number here, and that is worth seeing
     * in the diagnostics rather than silently discarding.
     * </p>
     */
    void recordIgnoredUpdate() {
        ignoredWorldUpdates++;
    }

    int ignoredWorldUpdates() {
        return ignoredWorldUpdates;
    }

    /**
     * Order-independent fingerprint of one cell, to be summed by the caller across the whole world.
     *
     * <p>
     * Block identity comes from the registry id, falling back to the object's identity hash when the registry
     * has no id for it. Fingerprints are only ever compared within a single measurement sweep, so an
     * in-run-stable identity is sufficient, and the fallback keeps unregistered blocks from all colliding on the
     * same value.
     * </p>
     */
    static long fingerprint(int x, int y, int z, Block block, int metadata) {
        long identity = 0L;
        if (block != null) {
            int registryId = Block.getIdFromBlock(block);
            identity = registryId > 0 ? registryId : System.identityHashCode(block);
        }
        long mixed = (long) x * 0x9E3779B97F4A7C15L;
        mixed += (long) y * 0xC2B2AE3D27D4EB4FL;
        mixed += (long) z * 0x165667B19E3779F9L;
        mixed ^= identity * 0x27D4EB2F165667C5L;
        mixed ^= (long) metadata * 0xD6E8FEB86659FD93L;
        mixed ^= mixed >>> 29;
        return mixed;
    }
}
