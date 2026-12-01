package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;

import org.junit.jupiter.api.Test;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

class PreviewPositionsTest {

    @Test
    void syntheticSceneSkipsAirAndHaloInNativePassOrder() {
        Block solid = new TestBlock(Material.rock);
        BlockPosition first = new BlockPosition(-2, 4, 0);
        BlockPosition second = new BlockPosition(-1, 4, 0);
        BlockPosition third = new BlockPosition(-2, 4, 1);
        BlockPosition last = new BlockPosition(-2, 5, 0);
        Map<BlockPosition, Block> blocks = new LinkedHashMap<>();
        blocks.put(last, solid);
        blocks.put(third, solid);
        blocks.put(second, solid);
        blocks.put(first, solid);
        BlockPosition dynamic = new BlockPosition(-1, 5, 1);
        blocks.put(dynamic, new TestBlock(Material.air));
        blocks.put(new BlockPosition(-1, 4, 1), Blocks.air);
        blocks.put(new BlockPosition(-3, 4, 0), solid);
        SyntheticBlockScene scene = new SyntheticBlockScene(
            "preview",
            first,
            new BlockPosition(-1, 5, 1),
            blocks,
            Collections.emptyMap(),
            Collections.emptyMap(),
            new Bounds3d(0, 0, 0, 2, 2, 2),
            Collections.emptyList());
        assertEquals(Arrays.asList(first, second, third, last, dynamic), scene.previewPositions());
    }

    private static final class TestBlock extends Block {

        TestBlock(Material material) {
            super(material);
        }
    }
}
