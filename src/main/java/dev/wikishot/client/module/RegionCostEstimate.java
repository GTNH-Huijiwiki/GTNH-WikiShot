package dev.wikishot.client.module;

import net.minecraft.client.resources.I18n;

import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelection;

/**
 * What one region import would cost, measured without building anything.
 *
 * <p>
 * Produced by {@link RegionPreflight} from counting only. It holds no block, NBT or world reference, so keeping
 * one around while the user decides costs nothing and cannot pin a world.
 * </p>
 */
final class RegionCostEstimate {

    final int dimensionId;
    private final BlockPosition minimum;
    private final BlockPosition maximum;
    final long sizeX;
    final long sizeY;
    final long sizeZ;
    final long volume;
    final long haloCells;
    /** Non-air blocks inside the selection itself, matching what the snapshot counts. */
    final int nonAirBlocks;
    /** TileEntities across selection and halo, matching what the snapshot actually copies as NBT. */
    final int tileEntities;
    /** Capturable entities in the selection body, counted as riding-chain roots the way capture stores them. */
    final int entities;
    final long preflightNanos;

    RegionCostEstimate(RegionSelection selection, int nonAirBlocks, int tileEntities, int entities,
        long preflightNanos) {
        this.dimensionId = selection.dimensionId;
        this.minimum = selection.minimum;
        this.maximum = selection.maximum;
        this.sizeX = selection.sizeX;
        this.sizeY = selection.sizeY;
        this.sizeZ = selection.sizeZ;
        this.volume = selection.volume;
        this.haloCells = RegionBudget.haloCells(selection.sizeX, selection.sizeY, selection.sizeZ);
        this.nonAirBlocks = nonAirBlocks;
        this.tileEntities = tileEntities;
        this.entities = entities;
        this.preflightNanos = preflightNanos;
    }

    /** One-line cost summary for the action label, tooltip and GUI status text. */
    String summary() {
        return I18n.format(
            "gui.wikishot.region.budget.summary",
            sizeX,
            sizeY,
            sizeZ,
            volume,
            nonAirBlocks,
            tileEntities,
            entities);
    }

    /**
     * True when this estimate still describes the exact selection the user is looking at.
     *
     * <p>
     * Compares the corner positions, not just the size: a same-sized selection somewhere else is a different
     * region and must not be imported on the strength of an older estimate.
     * </p>
     */
    boolean matches(RegionSelection selection) {
        return selection != null && selection.dimensionId == dimensionId
            && minimum.equals(selection.minimum)
            && maximum.equals(selection.maximum);
    }
}
