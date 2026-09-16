package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.resources.I18n;

import dev.wikishot.selection.RegionSelection;

/**
 * The single source of truth for region import limits.
 *
 * <p>
 * Preflight and capture both go through this class on purpose. The hard checks are pure arithmetic on the three
 * axis lengths, so they can run before any array, NBT or snapshot object exists, and the same numbers decide
 * whether a later allocation is allowed. Keeping both callers on one implementation is what stops the estimate
 * and the real allocation from drifting apart.
 * </p>
 *
 * <p>
 * Hard limits reject; soft limits only ask. A request under every soft limit imports silently, a request over any
 * of them needs an explicit second click, and a request over a hard limit is refused outright.
 * </p>
 */
final class RegionBudget {

    /** Selection cells. At the halo limit below this is the dominant array cost. */
    static final long MAX_CONTENT_CELLS = 1_000_000L;
    /** Selection plus its one-block halo; every per-cell array is sized from this. */
    static final long MAX_HALO_CELLS = 2_000_000L;
    /**
     * TileEntity NBT copies taken across the halo. Unlike the fixed-width arrays this one is unbounded per entry,
     * so it is the realistic out-of-memory driver: at a few KB of NBT each, this cap is the low tens of MB.
     */
    static final int MAX_TILE_ENTITIES = 4_096;
    /**
     * Entities captured from the selection body.
     *
     * <p>
     * Sized on the same reasoning as the TileEntity cap and deliberately smaller: entity NBT is unbounded per
     * entry too — a chest minecart or a modded creature carries its whole inventory — while a picture with more
     * than a thousand entities in it is not a picture of anything. Generous enough that an ordinary base, farm or
     * machine room imports without noticing, low enough that a mob-grinder floor is refused rather than swallowed.
     * </p>
     */
    static final int MAX_ENTITIES = 1_024;

    static final int SOFT_MAX_AXIS = 32;
    static final long SOFT_MAX_VOLUME = 32_768L;
    static final int SOFT_MAX_NON_AIR = 16_384;
    static final int SOFT_MAX_TILE_ENTITIES = 256;
    static final int SOFT_MAX_ENTITIES = 64;

    private RegionBudget() {}

    /** Halo cell count for a selection, computed with overflow-checked arithmetic and no allocation. */
    static long haloCells(long sizeX, long sizeY, long sizeZ) {
        return Math.multiplyExact(Math.multiplyExact(sizeX + 2L, sizeY + 2L), sizeZ + 2L);
    }

    /**
     * Pure arithmetic hard check. Must be called before the first large array, NBT copy or snapshot object of a
     * request exists.
     *
     * @throws RegionBudgetExceededException with a message naming the limit, the request and the shortfall
     */
    static void requireWithinHardLimits(RegionSelection selection) {
        long volume = selection.volume;
        if (volume > MAX_CONTENT_CELLS) {
            throw new RegionBudgetExceededException(
                "Selection has " + volume
                    + " cells; the hard limit is "
                    + MAX_CONTENT_CELLS
                    + ". Reduce the selection to at most "
                    + MAX_CONTENT_CELLS
                    + " blocks.");
        }
        long halo = haloCells(selection.sizeX, selection.sizeY, selection.sizeZ);
        if (halo > MAX_HALO_CELLS || halo > Integer.MAX_VALUE) {
            throw new RegionBudgetExceededException(
                "Selection plus its one-block halo has " + halo
                    + " cells; the hard limit is "
                    + MAX_HALO_CELLS
                    + ". Every per-cell array is sized from this number.");
        }
    }

    /**
     * Hard check for the TileEntity budget while counting.
     *
     * <p>
     * Takes the running total <em>after</em> the latest increment, so {@link #MAX_TILE_ENTITIES} entities are
     * allowed and the one past it is refused. This is the preflight form; {@link #requireTileEntityBudget(int)}
     * is the capture form, which asks before taking each NBT copy.
     * </p>
     *
     * @throws RegionBudgetExceededException when more TileEntities exist than may ever be copied
     */
    static void requireTileEntityCount(int countedSoFar) {
        if (countedSoFar > MAX_TILE_ENTITIES) {
            throw new RegionBudgetExceededException(
                "Selection and its halo contain more than " + MAX_TILE_ENTITIES
                    + " TileEntities; the hard limit exists because each one would be copied as unbounded NBT. "
                    + "Reduce the selection.");
        }
    }

    /**
     * Hard check for the TileEntity NBT budget. Called with the count that is about to be exceeded, before the
     * NBT copy is taken.
     *
     * <p>
     * Preflight already refuses an oversized request, so at capture time this is the time-of-check to
     * time-of-use guard: the world may have gained TileEntities between the estimate the user confirmed and the
     * snapshot actually being taken.
     * </p>
     *
     * @throws RegionBudgetExceededException before the copy that would exceed the budget
     */
    static void requireTileEntityBudget(int capturedSoFar) {
        if (capturedSoFar >= MAX_TILE_ENTITIES) {
            throw new RegionBudgetExceededException(
                "Selection and its halo contain more than " + MAX_TILE_ENTITIES
                    + " TileEntities; the hard limit exists because each one is copied as unbounded NBT. "
                    + "Reduce the selection.");
        }
    }

    /**
     * Hard check for the entity budget while counting.
     *
     * <p>
     * The preflight form: takes the running total after the latest increment, so {@link #MAX_ENTITIES} are
     * allowed and the one past it is refused — while preflight is still only counting live entities and has
     * written no NBT at all.
     * </p>
     *
     * @throws RegionBudgetExceededException when more entities are present than may ever be copied
     */
    static void requireEntityCount(int countedSoFar) {
        if (countedSoFar > MAX_ENTITIES) {
            throw new RegionBudgetExceededException(
                "Selection contains more than " + MAX_ENTITIES
                    + " capturable entities; the hard limit exists because each one would be copied as unbounded "
                    + "NBT. Reduce the selection.");
        }
    }

    /**
     * Hard check for the entity NBT budget, called with the count that is about to be exceeded and before the
     * compound is written.
     *
     * <p>
     * Preflight already refuses an oversized request, so this is the time-of-check to time-of-use guard: mobs
     * wander, and the world may have gained entities between the estimate the user confirmed and the snapshot
     * being taken.
     * </p>
     *
     * @throws RegionBudgetExceededException before the write that would exceed the budget
     */
    static void requireEntityBudget(int capturedSoFar) {
        if (capturedSoFar >= MAX_ENTITIES) {
            throw new RegionBudgetExceededException(
                "Selection contains more than " + MAX_ENTITIES
                    + " capturable entities; the hard limit exists because each one is copied as unbounded NBT. "
                    + "Reduce the selection.");
        }
    }

    /** Human-readable soft-limit breaches, empty when the request is inside every soft budget. */
    static List<String> softLimitBreaches(RegionCostEstimate estimate) {
        List<String> breaches = new ArrayList<>();
        long longestAxis = Math.max(estimate.sizeX, Math.max(estimate.sizeY, estimate.sizeZ));
        if (longestAxis > SOFT_MAX_AXIS) {
            breaches.add(I18n.format("gui.wikishot.region.budget.axis", longestAxis, SOFT_MAX_AXIS));
        }
        if (estimate.volume > SOFT_MAX_VOLUME) {
            breaches.add(I18n.format("gui.wikishot.region.budget.volume", estimate.volume, SOFT_MAX_VOLUME));
        }
        if (estimate.nonAirBlocks > SOFT_MAX_NON_AIR) {
            breaches.add(I18n.format("gui.wikishot.region.budget.non_air", estimate.nonAirBlocks, SOFT_MAX_NON_AIR));
        }
        if (estimate.tileEntities > SOFT_MAX_TILE_ENTITIES) {
            breaches
                .add(I18n.format("gui.wikishot.region.budget.tiles", estimate.tileEntities, SOFT_MAX_TILE_ENTITIES));
        }
        if (estimate.entities > SOFT_MAX_ENTITIES) {
            breaches.add(I18n.format("gui.wikishot.region.budget.entities", estimate.entities, SOFT_MAX_ENTITIES));
        }
        return breaches;
    }
}
