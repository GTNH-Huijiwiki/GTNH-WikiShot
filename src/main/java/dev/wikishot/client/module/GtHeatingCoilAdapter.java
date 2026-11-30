package dev.wikishot.client.module;

import java.util.Map;

import net.minecraft.block.Block;

import dev.wikishot.selection.BlockPosition;

/**
 * Finds the heating coils of one built structure and switches them between their stopped and working metadata.
 *
 * <p>
 * Everything here is in one place on purpose. The GUI learns only that a machine has a running state; the
 * renderer is not involved at all; and the region pipeline is untouched, because the switch is applied to the
 * frozen metadata map that would otherwise have been handed to the scene unchanged. What is left is a single
 * adapter that can be reasoned about — and checked — without a client.
 * </p>
 *
 * <p>
 * Both directions are the game's own values. Stopped is whatever {@code construct} placed. Working is that value
 * plus {@link GtHeatingCoilPlan#ACTIVE_METADATA_OFFSET}, which is exactly what
 * {@code BlockCasings5.getClientMeta} returns for a coil while {@code GTCoilTracker.isCoilActive} holds, and the
 * only thing {@code GTRendererBlock} needs in order to draw the coil's glowing overlay. No block is replaced, no
 * TileEntity is created, no recipe is started and no tick is advanced: the machine never runs, it is simply
 * frozen in the state a running one would be drawn in.
 * </p>
 */
final class GtHeatingCoilAdapter {

    private GtHeatingCoilAdapter() {}

    /**
     * Collects every coil of a built structure.
     *
     * <p>
     * Positions are kept in the map's own iteration order, which is the order the structure was placed in, so a
     * repeated build of the same machine at the same parameters produces an identical plan.
     * </p>
     *
     * @return a plan, possibly empty; never null
     */
    static GtHeatingCoilPlan plan(Map<BlockPosition, Block> blocks, Map<BlockPosition, Integer> metadata) {
        GtHeatingCoilAccess access = GtHeatingCoilAccess.resolved();
        if (access == null || blocks == null || metadata == null || blocks.isEmpty()) {
            return GtHeatingCoilPlan.empty();
        }
        BlockPosition[] positions = new BlockPosition[blocks.size()];
        boolean[] coilFlags = new boolean[blocks.size()];
        int[] metadatas = new int[blocks.size()];
        int index = 0;
        for (Map.Entry<BlockPosition, Block> placed : blocks.entrySet()) {
            positions[index] = placed.getKey();
            Integer value = metadata.get(placed.getKey());
            metadatas[index] = value == null ? 0 : value.intValue();
            coilFlags[index] = access.isHeatingCoil(placed.getValue())
                || isActiveFoundryCasing(placed.getValue(), metadatas[index]);
            index++;
        }
        return GtHeatingCoilPlan.scan(positions, coilFlags, metadatas);
    }

    /**
     * The two Exo-Foundry casings its structure wraps in {@code activeCoils}: they are no heating coils, but GregTech
     * lights them with the same tracker and the same metadata offset.
     */
    private static boolean isActiveFoundryCasing(Block block, int metadata) {
        int base = GtHeatingCoilPlan.baseMetadataOf(metadata);
        return block != null && (base == 4 || base == 12)
            && "gregtech.common.blocks.BlockCasingsFoundry".equals(
                block.getClass()
                    .getName());
    }

    /** Why the running state cannot be offered on this client, or {@code ""} when it can. */
    static String unavailableReason() {
        return GtHeatingCoilAccess.unavailableReason();
    }

    /**
     * Switches a frozen metadata map into one state.
     *
     * <p>
     * Applying the stopped state to a structure that was never switched is a no-op, and applying it to one that
     * was removes every offset again — the plan remembers the base metadata of each coil, so a round trip leaves
     * nothing behind.
     * </p>
     *
     * @return how many coil positions changed
     */
    static int apply(GtHeatingCoilPlan plan, GtCoilRuntimeState state, Map<BlockPosition, Integer> metadata) {
        if (plan == null || state == null || metadata == null) return 0;
        return plan.applyTo(metadata, state);
    }
}
