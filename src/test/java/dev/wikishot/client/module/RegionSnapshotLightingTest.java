package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.projectile.EntitySnowball;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

import org.junit.jupiter.api.Test;

import dev.wikishot.selection.BlockPosition;

class RegionSnapshotLightingTest {

    @Test
    void vanillaEntityChecksItsColumnAtZeroAndSamplesAtItsOwnHeight() {
        RegionSnapshotFixture cells = new RegionSnapshotFixture();
        cells.lightSamples[13] = RegionLightSample.uniform(12, 3, 5);
        cells.lightSamples[14] = RegionLightSample.uniform(4, 9, 5);
        RegionSnapshotWorld world = world(64, cells, 5, false, RegionLightingProfile.WORLD);
        assertTrue(world.blockExists(10, 0, -10));
        assertTrue(world.blockExists(11, 255, -10));
        assertFalse(world.blockExists(12, 64, -10));
        assertFalse(world.blockExists(10, -1, -10));
        assertFalse(world.blockExists(10, 256, -10));

        EntitySnowball entity = new EntitySnowball(world);
        entity.setPosition(10.5, 64, -9.5);
        assertEquals(packed(12, 3), entity.getBrightnessForRender(0));
        assertEquals(world.provider.lightBrightnessTable[7], entity.getBrightness(0));
        entity.setPosition(11.5, 64, -9.5);
        assertEquals(packed(4, 9), entity.getBrightnessForRender(0));
        assertEquals(world.provider.lightBrightnessTable[9], entity.getBrightness(0));
        entity.setPosition(12.5, 64, -9.5);
        assertEquals(0, entity.getBrightnessForRender(0));
        assertEquals(0F, entity.getBrightness(0));
    }

    @Test
    void vanillaBlockAppliesItsOwnMinimumLightToTheSnapshotSample() {
        RegionSnapshotFixture cells = new RegionSnapshotFixture();
        Block lamp = new Block(Material.glass) {};
        lamp.setLightLevel(0.8F);
        cells.blocks[13] = lamp;
        cells.lightSamples[13] = RegionLightSample.uniform(3, 2, 5);
        RegionSnapshotWorld world = world(64, cells, 5, false, RegionLightingProfile.WORLD);
        assertEquals(packed(3, 12), lamp.getMixedBrightnessForBlock(world, 10, 64, -10));
    }

    @Test
    void savedChannelsAndScalarLightUseTheirOwnWorldHeightRules() {
        RegionSnapshotFixture cells = new RegionSnapshotFixture();
        cells.lightSamples[13] = RegionLightSample.uniform(10, 2, 6);
        RegionSnapshotWorld floor = world(0, cells, 6, false, RegionLightingProfile.WORLD);
        assertEquals(10, floor.getSkyBlockTypeBrightness(EnumSkyBlock.Sky, 10, -1, -10));
        assertEquals(2, floor.getSavedLightValue(EnumSkyBlock.Block, 10, -1, -10));
        assertEquals(0, floor.getBlockLightValue(10, -1, -10));
        assertEquals(4, floor.getBlockLightValue_do(10, 0, -10, false));
        assertEquals(10, floor.getFullBlockLightValue(10, 0, -10));
        assertEquals(packed(10, 2), floor.getLightBrightnessForSkyBlocks(10, 0, -10, -1));
        assertEquals(packed(10, 8), floor.getLightBrightnessForSkyBlocks(10, 0, -10, 8));
        assertEquals(packed(10, 15), floor.getLightBrightnessForSkyBlocks(10, 0, -10, 20));

        RegionSnapshotWorld ceiling = world(255, cells, 6, false, RegionLightingProfile.WORLD);
        assertEquals(packed(15, 0), ceiling.getLightBrightnessForSkyBlocks(10, 256, -10, 0));
        assertEquals(10, ceiling.getSavedLightValue(EnumSkyBlock.Sky, 10, 256, -10));
        assertEquals(2, ceiling.getSavedLightValue(EnumSkyBlock.Block, 10, 256, -10));
        assertEquals(4, ceiling.getBlockLightValue(10, 256, -10));
        assertEquals(10, ceiling.getFullBlockLightValue(10, 256, -10));
        assertEquals(packed(15, 0), ceiling.getLightBrightnessForSkyBlocks(10, 128, -10, 0));
        assertEquals(packed(15, 0), ceiling.getLightBrightnessForSkyBlocks(12, 255, -10, 0));
        assertEquals(15, ceiling.getBlockLightValue(30000000, 50, -10));
    }

    @Test
    void worldLightingHonorsSkylessDimensionsAndStudioKeepsItsEnvironmentLight() {
        RegionSnapshotFixture cells = new RegionSnapshotFixture();
        cells.lightSamples[13] = RegionLightSample.uniform(0, 6, 9);
        RegionSnapshotWorld dark = world(64, cells, 9, true, RegionLightingProfile.WORLD);
        assertEquals(0, dark.getSkyBlockTypeBrightness(EnumSkyBlock.Sky, 10, 64, -10));
        assertEquals(0, dark.getSavedLightValue(EnumSkyBlock.Sky, 10, 64, -10));
        assertEquals(15, dark.getSavedLightValue(EnumSkyBlock.Sky, 12, 64, -10));
        assertEquals(6, dark.getSavedLightValue(EnumSkyBlock.Block, 10, 64, -10));
        assertEquals(packed(0, 8), dark.getLightBrightnessForSkyBlocks(10, 64, -10, 8));
        assertEquals(packed(0, 0), dark.getLightBrightnessForSkyBlocks(10, 256, -10, 0));
        assertEquals(dark.provider.lightBrightnessTable[6], dark.getLightBrightness(10, 64, -10));

        RegionSnapshotWorld studio = world(64, cells, 9, true, RegionLightingProfile.BRIGHT_STUDIO);
        assertEquals(0, studio.getSkyBlockTypeBrightness(EnumSkyBlock.Sky, 10, 64, -10));
        assertEquals(packed(15, 6), studio.getLightBrightnessForSkyBlocks(10, 64, -10, 0));
        assertEquals(studio.provider.lightBrightnessTable[15], studio.getLightBrightness(10, 64, -10));
    }

    private static RegionSnapshotWorld world(int y, RegionSnapshotFixture cells, int skylightSubtracted,
        boolean hasNoSky, RegionLightingProfile lighting) {
        RegionSnapshot snapshot = cells.singleBlock(0, new BlockPosition(10, y, -10), skylightSubtracted);
        WorldProviderSurface provider = new WorldProviderSurface() {

            @Override
            protected void registerWorldChunkManager() {}
        };
        provider.hasNoSky = hasNoSky;
        WorldSettings settings = new WorldSettings(
            0L,
            WorldSettings.GameType.SURVIVAL,
            false,
            false,
            WorldType.DEFAULT);
        return new RegionSnapshotWorld(provider, settings, snapshot, lighting, Collections.emptyMap());
    }

    private static int packed(int sky, int block) {
        return sky << 20 | block << 4;
    }
}
