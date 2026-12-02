package dev.wikishot.client.module;

import java.util.Collections;

import net.minecraft.block.Block;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelection;

final class RegionSnapshotFixture {

    final Block[] blocks = new Block[27];
    final int[] lightSamples = new int[27];

    /** One content cell, surrounded by its 3x3x3 capture in Y, Z, X order. */
    RegionSnapshot singleBlock(int dimension, BlockPosition point, int skylightSubtracted) {
        return new RegionSnapshot(
            new RegionSelection(dimension, point, point),
            point.x - 1,
            point.y - 1,
            point.z - 1,
            point.x + 1,
            point.y + 1,
            point.z + 1,
            3,
            3,
            256,
            skylightSubtracted,
            blocks,
            new int[27],
            lightSamples,
            new byte[27 * 6],
            new BiomeGenBase[9],
            Collections.emptyList(),
            Collections.emptyList(),
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0L,
            0L);
    }
}
