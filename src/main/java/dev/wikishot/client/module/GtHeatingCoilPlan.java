package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import dev.wikishot.selection.BlockPosition;

/**
 * Where a built structure's heating coils are, and what metadata each of them carries when the machine runs.
 *
 * <p>
 * This is deliberately free of Minecraft and GregTech types: it is given positions, coil flags and metadata as
 * plain arrays, and it hands back metadata as plain integers. That is what makes the whole running-state feature
 * verifiable without a client — see {@code GtCoilRuntimeChecks} — and it keeps the one number that has to be
 * right ({@link #ACTIVE_METADATA_OFFSET}) in exactly one place.
 * </p>
 *
 * <p>
 * The offset is not a guess. {@code gregtech.common.blocks.BlockCasings5.getClientMeta} is compiled to
 * {@code meta = world.getBlockMetadata(x, y, z); if (GTCoilTracker.isCoilActive(...)) meta += 16; return meta;},
 * {@code getTextureIndex} is {@code 128 | (meta % 16)}, and {@code getTextures} picks the tier texture from
 * {@code meta % 16} and adds the glowing overlay under {@code if (meta >= 16)}. GregTech never stores the active
 * flag in the world — 1.7.10 metadata is four bits wide — the value is produced on the client from the coil
 * tracker and fed straight into the renderer. Writing the same value into a frozen scene is therefore the native
 * running state, not an imitation of it.
 * </p>
 *
 * <p>
 * Coil tiers are metadata {@code 0..13}; {@code BlockCasings5.getCoilHeatFromDamage} maps that range onto
 * {@code HeatingCoilLevel.LV .. MAX} and everything above it onto {@code None}. Metadata outside the range is
 * ignored rather than guessed at, so an unknown casing never gets an offset applied to it.
 * </p>
 */
final class GtHeatingCoilPlan {

    /** Proven by {@code BlockCasings5.getClientMeta}: the active variant of a coil is {@code base + 16}. */
    static final int ACTIVE_METADATA_OFFSET = 16;
    /** Highest metadata {@code BlockCasings5.getCoilHeatFromDamage} still calls a coil. */
    static final int MAX_COIL_METADATA = 13;

    private static final GtHeatingCoilPlan EMPTY = new GtHeatingCoilPlan(new BlockPosition[0], new int[0]);

    private final BlockPosition[] positions;
    private final int[] baseMetadata;

    private GtHeatingCoilPlan(BlockPosition[] positions, int[] baseMetadata) {
        this.positions = positions;
        this.baseMetadata = baseMetadata;
    }

    static GtHeatingCoilPlan empty() {
        return EMPTY;
    }

    /**
     * Collects the coil blocks of one built structure.
     *
     * <p>
     * The three arrays are parallel and come from the caller's own iteration order, which is stable for a stable
     * build: the same structure always produces the same plan, which is what makes the frozen scene reproducible.
     * </p>
     *
     * @param positions every placed position, in the caller's order
     * @param coilFlags whether the block at that position is a heating coil
     * @param metadata  the metadata the build produced at that position
     */
    static GtHeatingCoilPlan scan(BlockPosition[] positions, boolean[] coilFlags, int[] metadata) {
        if (positions == null || coilFlags == null || metadata == null) return EMPTY;
        int count = Math.min(positions.length, Math.min(coilFlags.length, metadata.length));
        List<BlockPosition> keptPositions = new ArrayList<>();
        List<Integer> keptMetadata = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            if (!coilFlags[index]) continue;
            BlockPosition position = positions[index];
            if (position == null) continue;
            int base = baseMetadataOf(metadata[index]);
            if (base < 0) continue;
            keptPositions.add(position);
            keptMetadata.add(Integer.valueOf(base));
        }
        if (keptPositions.isEmpty()) return EMPTY;
        int[] bases = new int[keptMetadata.size()];
        for (int index = 0; index < bases.length; index++) {
            bases[index] = keptMetadata.get(index)
                .intValue();
        }
        return new GtHeatingCoilPlan(keptPositions.toArray(new BlockPosition[keptPositions.size()]), bases);
    }

    /**
     * The stopped metadata of a coil, or {@code -1} when this metadata is not a coil at all.
     *
     * <p>
     * A value at or above the offset is accepted and normalised: a build that already produced the active variant
     * still names the same coil, and {@link #applyTo} then restores the stopped value instead of stacking a
     * second offset on top of it.
     * </p>
     */
    static int baseMetadataOf(int metadata) {
        if (metadata >= 0 && metadata <= MAX_COIL_METADATA) return metadata;
        int normalised = metadata - ACTIVE_METADATA_OFFSET;
        if (normalised >= 0 && normalised <= MAX_COIL_METADATA) return normalised;
        return -1;
    }

    /** Whether this structure has anything a running state could change. */
    boolean supported() {
        return positions.length > 0;
    }

    int size() {
        return positions.length;
    }

    BlockPosition position(int index) {
        return positions[index];
    }

    int baseMetadata(int index) {
        return baseMetadata[index];
    }

    /** The metadata this coil carries in the given state. The coil's own tier is preserved in both. */
    int metadata(int index, GtCoilRuntimeState state) {
        int base = baseMetadata[index];
        return state == GtCoilRuntimeState.WORKING ? base + ACTIVE_METADATA_OFFSET : base;
    }

    /**
     * Writes the plan's metadata for one state into a frozen metadata map, in place.
     *
     * <p>
     * This is the only place the running state touches the scene. It runs once, before the scene is handed to the
     * renderer, so the result is a static picture: dragging the camera, changing the lighting or exporting twice
     * cannot advance anything, because there is nothing left to advance.
     * </p>
     *
     * @return how many positions actually changed, which is also how many coils were not already in that state
     */
    int applyTo(Map<BlockPosition, Integer> metadata, GtCoilRuntimeState state) {
        if (metadata == null || metadata.isEmpty()) return 0;
        int changed = 0;
        for (int index = 0; index < positions.length; index++) {
            Integer current = metadata.get(positions[index]);
            if (current == null) continue;
            int target = metadata(index, state);
            if (current.intValue() == target) continue;
            metadata.put(positions[index], Integer.valueOf(target));
            changed++;
        }
        return changed;
    }

    /** Read-only summary for the debug drawer. */
    List<String> describe() {
        if (!supported()) return Collections.emptyList();
        return Collections.singletonList("Coils: slots=" + positions.length + ", offset=" + ACTIVE_METADATA_OFFSET);
    }

    @Override
    public String toString() {
        return "coils=" + positions.length + " bases=" + Arrays.toString(baseMetadata);
    }
}
