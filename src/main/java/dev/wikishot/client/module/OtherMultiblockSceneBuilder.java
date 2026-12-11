package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * Builds an {@link OtherMultiblockDefinition} inside an isolated {@link MultiblockPreviewWorld} and freezes the result
 * into an immutable {@link SyntheticBlockScene}.
 */
final class OtherMultiblockSceneBuilder {

    private static final int ORIGIN_X = 0;
    private static final int ORIGIN_Y = 64;
    private static final int ORIGIN_Z = 0;
    private static final int MAX_BLOCK_WRITES = 6144;
    private static final int MAX_TILE_ENTITIES = 4096;
    private static final double MAX_TESR_BOUNDS_MARGIN = 4.0D;

    private OtherMultiblockSceneBuilder() {}

    static BlockScene build(World sourceWorld, OtherMultiblockDefinition definition,
        Map<String, String> parameterValues) {
        long started = System.nanoTime();
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld previewWorld = new MultiblockPreviewWorld(sourceWorld, journal, MAX_TILE_ENTITIES, true);
        MultiblockPreviewPlayer actor = new MultiblockPreviewPlayer(previewWorld);
        previewWorld.setPreviewActor(actor);

        BlockPosition origin = new BlockPosition(ORIGIN_X, ORIGIN_Y, ORIGIN_Z);
        List<String> debugLines = new ArrayList<>();
        debugLines.add("Definition: " + definition.subjectId() + " (" + definition.modId() + ")");
        try {
            definition.build(previewWorld, origin, parameterValues, debugLines);
            return freeze(definition, previewWorld, debugLines, started);
        } finally {
            try {
                definition.cleanupAfterFreeze();
            } catch (RuntimeException | LinkageError cleanupFailure) {
                WikiShot.LOG.warn(
                    "Other multiblock post-freeze cleanup failed: subject={}",
                    definition.subjectId(),
                    cleanupFailure);
            }
        }
    }

    private static BlockScene freeze(OtherMultiblockDefinition definition, MultiblockPreviewWorld world,
        List<String> debugLines, long startedNanos) {
        Map<BlockPosition, Block> blocks = new LinkedHashMap<>();
        Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (Map.Entry<BlockPosition, Block> entry : world.placedBlocks()
            .entrySet()) {
            BlockPosition position = entry.getKey();
            Block block = entry.getValue();
            if (block == null || block.getMaterial() == Material.air) {
                // Keep air-material blocks that carry a TileEntity (notably Thaumcraft's BlockAiry Aura Node).
                if (!world.placedTileEntities()
                    .containsKey(position)) {
                    continue;
                }
            }
            blocks.put(position, block);
            metadata.put(position, Integer.valueOf(world.metadataOf(position)));
            if (position.x < minX) minX = position.x;
            if (position.y < minY) minY = position.y;
            if (position.z < minZ) minZ = position.z;
            if (position.x > maxX) maxX = position.x;
            if (position.y > maxY) maxY = position.y;
            if (position.z > maxZ) maxZ = position.z;
        }

        if (blocks.isEmpty()) {
            throw new IllegalStateException("Structure builder produced no blocks: " + definition.subjectId());
        }

        Map<BlockPosition, NBTTagCompound> frozenTiles = new LinkedHashMap<>();
        double boundsMinX = 0.0D;
        double boundsMinY = 0.0D;
        double boundsMinZ = 0.0D;
        double boundsMaxX = maxX - minX + 1.0D;
        double boundsMaxY = maxY - minY + 1.0D;
        double boundsMaxZ = maxZ - minZ + 1.0D;

        for (Map.Entry<BlockPosition, TileEntity> entry : world.placedTileEntities()
            .entrySet()) {
            BlockPosition position = entry.getKey();
            TileEntity tileEntity = entry.getValue();
            if (tileEntity == null || !blocks.containsKey(position)) continue;
            NBTTagCompound tag = new NBTTagCompound();
            try {
                tileEntity.writeToNBT(tag);
                tag.setInteger("x", position.x);
                tag.setInteger("y", position.y);
                tag.setInteger("z", position.z);
                frozenTiles.put(position, tag);
            } catch (RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn(
                    "Other multiblock TileEntity freeze skipped: subject={}, pos={}, class={}",
                    definition.subjectId(),
                    position,
                    tileEntity.getClass()
                        .getName(),
                    failure);
            }
            if (TileEntityRendererDispatcher.instance.hasSpecialRenderer(tileEntity)) {
                try {
                    AxisAlignedBB box = tileEntity.getRenderBoundingBox();
                    if (box != null && box != TileEntity.INFINITE_EXTENT_AABB
                        && Double.isFinite(box.minX)
                        && Double.isFinite(box.maxX)
                        && Double.isFinite(box.minY)
                        && Double.isFinite(box.maxY)
                        && Double.isFinite(box.minZ)
                        && Double.isFinite(box.maxZ)) {
                        double relMinX = box.minX - minX;
                        double relMinY = box.minY - minY;
                        double relMinZ = box.minZ - minZ;
                        double relMaxX = box.maxX - minX;
                        double relMaxY = box.maxY - minY;
                        double relMaxZ = box.maxZ - minZ;
                        if (relMinX >= -MAX_TESR_BOUNDS_MARGIN
                            && relMaxX <= (maxX - minX + 1.0D) + MAX_TESR_BOUNDS_MARGIN
                            && relMinY >= -MAX_TESR_BOUNDS_MARGIN
                            && relMaxY <= (maxY - minY + 1.0D) + MAX_TESR_BOUNDS_MARGIN
                            && relMinZ >= -MAX_TESR_BOUNDS_MARGIN
                            && relMaxZ <= (maxZ - minZ + 1.0D) + MAX_TESR_BOUNDS_MARGIN) {
                            boundsMinX = Math.min(boundsMinX, relMinX);
                            boundsMinY = Math.min(boundsMinY, relMinY);
                            boundsMinZ = Math.min(boundsMinZ, relMinZ);
                            boundsMaxX = Math.max(boundsMaxX, relMaxX);
                            boundsMaxY = Math.max(boundsMaxY, relMaxY);
                            boundsMaxZ = Math.max(boundsMaxZ, relMaxZ);
                        }
                    }
                } catch (RuntimeException | LinkageError ignored) {}
            }
        }

        long buildMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
        debugLines.add(
            "Blocks: " + blocks.size()
                + ", TileEntities: "
                + frozenTiles.size()
                + ", size="
                + (maxX - minX + 1)
                + "x"
                + (maxY - minY + 1)
                + "x"
                + (maxZ - minZ + 1)
                + ", buildMs="
                + buildMillis);

        return new SyntheticBlockScene(
            definition.subjectId(),
            new BlockPosition(minX, minY, minZ),
            new BlockPosition(maxX, maxY, maxZ),
            blocks,
            metadata,
            frozenTiles,
            new Bounds3d(boundsMinX, boundsMinY, boundsMinZ, boundsMaxX, boundsMaxY, boundsMaxZ),
            debugLines,
            false,
            Collections.<BlockPosition>emptySet());
    }
}
