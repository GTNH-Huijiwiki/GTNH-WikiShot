package dev.wikishot.client.module;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import dev.wikishot.WikiShot;
import dev.wikishot.selection.BlockPosition;

/** The block and tile data handed to the synthetic scene after a GregTech preview build. */
final class GtFrozenStructure {

    final Map<BlockPosition, Block> blocks;
    final Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
    final Map<BlockPosition, NBTTagCompound> tileNbt = new LinkedHashMap<>();
    final BlockPosition minimum;
    final BlockPosition maximum;
    final int coilSlots;
    final int coilLit;
    final BeaconBeamPlan beacons;
    final int droppedTiles;

    GtFrozenStructure(GtMultiblockEntry entry, MultiblockPreviewWorld world, MultiblockStructureParameters parameters) {
        blocks = new LinkedHashMap<>(world.placedBlocks());
        int minimumX = Integer.MAX_VALUE;
        int minimumY = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumY = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (BlockPosition position : blocks.keySet()) {
            metadata.put(position, Integer.valueOf(world.metadataOf(position)));
            minimumX = Math.min(minimumX, position.x);
            minimumY = Math.min(minimumY, position.y);
            minimumZ = Math.min(minimumZ, position.z);
            maximumX = Math.max(maximumX, position.x);
            maximumY = Math.max(maximumY, position.y);
            maximumZ = Math.max(maximumZ, position.z);
        }
        minimum = new BlockPosition(minimumX, minimumY, minimumZ);
        maximum = new BlockPosition(maximumX, maximumY, maximumZ);

        // One pass, before the freeze: the running state is metadata, and nothing after this point writes it.
        GtHeatingCoilPlan coilPlan = GtHeatingCoilAdapter.plan(blocks, metadata);
        coilSlots = coilPlan.size();
        coilLit = parameters != null && parameters.coilRuntime == GtCoilRuntimeState.WORKING
            ? GtHeatingCoilAdapter.apply(coilPlan, GtCoilRuntimeState.WORKING, metadata)
            : 0;
        // A beam is not metadata, so nothing is written here. This is only where the structure is asked which of
        // its blocks are beacons; the state is frozen by the scene, once per frame, because the vanilla renderer
        // advances the beam scale every time it draws one.
        beacons = BeaconBeamAdapter.plan(blocks);

        if (world.journal()
            .tileEntityOverflows() > 0) {
            throw new MultiblockConstructionDriver.StageFailure(
                MultiblockConstructionDriver.STAGE_FREEZE,
                "Structure needed more than " + MultiblockConstructionDriver.MAX_TILE_ENTITIES + " TileEntities",
                null);
        }
        logHatches(entry, world, parameters);
        int failures = 0;
        for (Map.Entry<BlockPosition, TileEntity> tile : world.placedTileEntities()
            .entrySet()) {
            try {
                NBTTagCompound nbt = new NBTTagCompound();
                tile.getValue()
                    .writeToNBT(nbt);
                if (nbt.getString("id")
                    .isEmpty()) {
                    failures++;
                    continue;
                }
                tileNbt.put(tile.getKey(), nbt);
            } catch (RuntimeException | LinkageError failure) {
                failures++;
                WikiShot.LOG.warn(
                    "Structure TileEntity could not be frozen and is dropped from the scene: subject={}, "
                        + "stage=freeze, class={}, pos={}",
                    entry.subjectId,
                    tile.getValue()
                        .getClass()
                        .getName(),
                    tile.getKey(),
                    failure);
            }
        }
        droppedTiles = failures;
    }

    /** Says which hatches the built structure holds, the one thing the two hatch builds are meant to differ in. */
    private static void logHatches(GtMultiblockEntry entry, MultiblockPreviewWorld world,
        MultiblockStructureParameters parameters) {
        Map<String, Integer> kinds = new java.util.TreeMap<>();
        int count = 0;
        for (TileEntity tileEntity : world.placedTileEntities()
            .values()) {
            String kind = GtMultiblockAccess.hatchKind(tileEntity);
            if (kind == null) continue;
            kinds.merge(kind, Integer.valueOf(1), Integer::sum);
            count++;
        }
        WikiShot.LOG.info(
            "Structure hatches: module={}, subject={}, requested={}, placed={}, kinds={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            Boolean.valueOf(parameters != null && parameters.hatches),
            Integer.valueOf(count),
            kinds);
    }
}
