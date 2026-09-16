package dev.wikishot.client.module;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.block.WikiShotBlocks;
import dev.wikishot.selection.RegionSelection;

/**
 * Counts what a region import would cost, without building any of it.
 *
 * <p>
 * This walks the same cells {@link RegionSnapshot#capture} would, but it only increments counters: it allocates
 * no per-cell array, copies no TileEntity NBT and constructs no snapshot. The one allocation it makes is the
 * small {@link RegionCostEstimate} it returns, and even that holds no world reference.
 * </p>
 *
 * <p>
 * The hard budget is applied before the walk starts, so an oversized request is refused by arithmetic alone
 * rather than by running out of memory partway through counting.
 * </p>
 *
 * <p>
 * The TileEntity budget is enforced here too, while still only counting. That is the point of doing it in
 * preflight: an oversized request is refused before the user is ever offered a confirmation, so no NBT copy is
 * ever started for it. {@code RegionSnapshot.capture} keeps its own per-copy check as the time-of-check to
 * time-of-use guard for a world that changed after the user confirmed.
 * </p>
 *
 * <p>
 * Counting scope is deliberately identical to what the snapshot allocates: non-air is counted inside the
 * selection only, while TileEntities are counted across selection and halo, because capture takes an NBT copy of
 * every TileEntity in the halo so neighbouring TESRs can query each other.
 * </p>
 *
 * <p>
 * Selection anchors are skipped exactly as air is, through the same
 * {@link WikiShotBlocks#isSelectionAnchor(net.minecraft.block.Block)} predicate capture uses, so the numbers the
 * user confirms describe the snapshot they actually get.
 * </p>
 */
final class RegionPreflight {

    private RegionPreflight() {}

    /**
     * @throws RegionBudgetExceededException when the request is outside a hard limit; nothing has been
     *                                       allocated at that point
     * @throws IllegalArgumentException      when the selection itself is invalid, for example an out-of-range Y
     * @throws IllegalStateException         when the selection or its halo is not fully loaded
     */
    static RegionCostEstimate estimate(World world, RegionSelection selection) {
        if (world == null || selection == null) {
            throw new IllegalArgumentException("World and selection are required");
        }
        // Arithmetic only, before any walk or allocation.
        RegionBudget.requireWithinHardLimits(selection);

        int worldHeight = world.getHeight();
        if (selection.minimum.y < 0 || selection.maximum.y >= worldHeight) {
            throw new IllegalArgumentException(
                "Selection Y range " + selection.minimum.y
                    + ".."
                    + selection.maximum.y
                    + " is outside world height 0.."
                    + (worldHeight - 1));
        }
        // Same overflow-checked form as RegionSnapshot.capture. Y is already validated against the world
        // height above, so it cannot overflow and is left plain there too.
        int minimumX = Math.addExact(selection.minimum.x, -1);
        int minimumY = selection.minimum.y - 1;
        int minimumZ = Math.addExact(selection.minimum.z, -1);
        int maximumX = Math.addExact(selection.maximum.x, 1);
        int maximumY = selection.maximum.y + 1;
        int maximumZ = Math.addExact(selection.maximum.z, 1);
        if (!world.checkChunksExist(minimumX, 0, minimumZ, maximumX, worldHeight - 1, maximumZ)) {
            throw new IllegalStateException("Selection or its one-block halo contains unloaded chunks");
        }

        long started = System.nanoTime();
        // Counted first, and counted only: collectRoots asks the world for the entities in the selection body
        // and collapses riding chains, but writes no NBT. The hard limit is applied here so an oversized request
        // is refused before the user is ever offered a confirmation, and therefore before capture could write a
        // single entity compound.
        int entities = 0;
        try {
            entities = RegionEntityCapture.collectRoots(world, selection)
                .size();
        } catch (RegionBudgetExceededException budget) {
            throw budget;
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn(
                "Region entity preflight count failed, estimating zero: stage=preflight-entities, dimension={}",
                selection.dimensionId,
                failure);
        }
        RegionBudget.requireEntityCount(entities);
        int nonAir = 0;
        int tileEntities = 0;
        for (int y = minimumY; y <= maximumY; y++) {
            if (y < 0 || y >= worldHeight) continue;
            for (int z = minimumZ; z <= maximumZ; z++) {
                for (int x = minimumX; x <= maximumX; x++) {
                    Block block = world.getBlock(x, y, z);
                    if (block == null) block = Blocks.air;
                    // The anchor is a real-world marker only. Counting it here would inflate the non-air figure
                    // the user is asked to confirm, and capture is about to store the same cell as air anyway.
                    if (block == Blocks.air || block.isAir(world, x, y, z) || WikiShotBlocks.isSelectionAnchor(block)) {
                        continue;
                    }
                    if (contains(selection, x, y, z)) nonAir++;
                    // Only a null check; no NBT is written and no copy is made.
                    if (world.getTileEntity(x, y, z) != null) {
                        tileEntities++;
                        // Refuse here, while still only counting. Without this the request would be accepted,
                        // shown to the user and only fail partway through capture, after NBT had been copied.
                        RegionBudget.requireTileEntityCount(tileEntities);
                    }
                }
            }
        }
        RegionCostEstimate estimate = new RegionCostEstimate(
            selection,
            nonAir,
            tileEntities,
            entities,
            System.nanoTime() - started);
        WikiShot.LOG.info(
            "Region import preflight: stage=preflight, dimension={}, min={}, max={}, size={}x{}x{}, volume={}, "
                + "haloCells={}, nonAir={}, tileEntities={}, entities={}, softBreaches={}, preflightMs={}",
            estimate.dimensionId,
            selection.minimum,
            selection.maximum,
            estimate.sizeX,
            estimate.sizeY,
            estimate.sizeZ,
            estimate.volume,
            estimate.haloCells,
            estimate.nonAirBlocks,
            estimate.tileEntities,
            estimate.entities,
            RegionBudget.softLimitBreaches(estimate)
                .size(),
            String.format(java.util.Locale.ROOT, "%.3f", estimate.preflightNanos / 1_000_000.0D));
        return estimate;
    }

    private static boolean contains(RegionSelection selection, int x, int y, int z) {
        return x >= selection.minimum.x && x <= selection.maximum.x
            && y >= selection.minimum.y
            && y <= selection.maximum.y
            && z >= selection.minimum.z
            && z <= selection.maximum.z;
    }
}
