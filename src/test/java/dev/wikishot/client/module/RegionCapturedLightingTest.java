package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collections;

import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EntitySnowball;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.SaveHandlerMP;

import org.junit.jupiter.api.Test;

import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelection;

class RegionCapturedLightingTest {

    @Test
    void slabKeepsItsOwnDarkCellAndTheBrighterNeighborUsedForRendering() {
        CaptureWorld source = new CaptureWorld(true);
        source.slabY = 64;
        ExtendedBlockStorage section = new ExtendedBlockStorage(64, false);
        source.chunk.getBlockStorageArray()[4] = section;
        section.setExtBlocklightValue(9, 0, 8, 14);
        assertSlabLight(source);

        RegionSnapshotWorld snapshot = source.captureAt(64);
        section.setExtBlocklightValue(9, 0, 8, 1);
        assertSlabLight(snapshot);
    }

    private static void assertSlabLight(World world) {
        assertEquals(0, world.getSavedLightValue(EnumSkyBlock.Block, 8, 64, 8));
        assertEquals(14, world.getSkyBlockTypeBrightness(EnumSkyBlock.Block, 8, 64, 8));
        assertEquals(0, world.getBlockLightValue_do(8, 64, 8, false));
        assertEquals(0, world.getFullBlockLightValue(8, 64, 8));
        assertEquals(14, world.getBlockLightValue(8, 64, 8));
        assertEquals(
            14 << 4,
            world.getBlock(8, 64, 8)
                .getMixedBrightnessForBlock(world, 8, 64, 8));
        EntitySnowball entity = snowball(world);
        assertEquals(14 << 4, entity.getBrightnessForRender(0));
        assertEquals(world.provider.lightBrightnessTable[14], entity.getBrightness(0));
    }

    @Test
    void entityInARoofedEmptySectionUsesScalarDaylightEvenWhenSavedSkyIsDark() {
        CaptureWorld source = new CaptureWorld(false);
        source.skylightSubtracted = 5;
        source.chunk.heightMap[8 << 4 | 8] = 100;
        assertNull(source.chunk.getBlockStorageArray()[4]);
        assertRoofedAirLight(source);

        RegionSnapshotWorld snapshot = source.captureAt(64);
        source.chunk.heightMap[8 << 4 | 8] = 0;
        source.skylightSubtracted = 0;
        assertRoofedAirLight(snapshot);
    }

    private static void assertRoofedAirLight(World world) {
        assertEquals(0, world.getSavedLightValue(EnumSkyBlock.Sky, 8, 64, 8));
        assertEquals(0, world.getSkyBlockTypeBrightness(EnumSkyBlock.Sky, 8, 64, 8));
        assertEquals(10, world.getBlockLightValue_do(8, 64, 8, false));
        assertEquals(15, world.getFullBlockLightValue(8, 64, 8));
        EntitySnowball entity = snowball(world);
        assertEquals(0, entity.getBrightnessForRender(0));
        assertEquals(world.provider.lightBrightnessTable[10], entity.getBrightness(0));
    }

    @Test
    void skylessEmptySectionKeepsTheStoredSkyResultSeparateFromRenderedSky() {
        CaptureWorld source = new CaptureWorld(true);
        assertEquals(15, source.getSavedLightValue(EnumSkyBlock.Sky, 8, 64, 8));
        RegionSnapshotWorld snapshot = source.captureAt(64);
        assertEquals(15, snapshot.getSavedLightValue(EnumSkyBlock.Sky, 8, 64, 8));
        assertEquals(0, snapshot.getSkyBlockTypeBrightness(EnumSkyBlock.Sky, 8, 64, 8));
        assertEquals(0, snapshot.getFullBlockLightValue(8, 64, 8));
    }

    @Test
    void slabNextToAnEmptySectionSeesScalarDaylightFromItsNeighbor() {
        CaptureWorld source = new CaptureWorld(false);
        source.skylightSubtracted = 5;
        source.slabY = 63;
        source.chunk.heightMap[8 << 4 | 8] = 100;
        source.chunk.getBlockStorageArray()[3] = new ExtendedBlockStorage(48, true);
        assertEquals(10, source.getBlockLightValue(8, 63, 8));
        assertEquals(0, source.getLightBrightnessForSkyBlocks(8, 63, 8, 0));
        RegionSnapshotWorld snapshot = source.captureAt(63);
        assertEquals(10, snapshot.getBlockLightValue(8, 63, 8));
        assertEquals(0, snapshot.getBlockLightValue_do(8, 63, 8, false));
        assertEquals(0, snapshot.getLightBrightnessForSkyBlocks(8, 63, 8, 0));
    }

    @Test
    void scalarLightAboveTheWorldReadsTheTopCellDirectly() {
        CaptureWorld source = new CaptureWorld(true);
        source.slabY = 255;
        ExtendedBlockStorage section = new ExtendedBlockStorage(240, false);
        source.chunk.getBlockStorageArray()[15] = section;
        section.setExtBlocklightValue(9, 15, 8, 14);
        assertEquals(14, source.getBlockLightValue(8, 255, 8));
        assertEquals(0, source.getBlockLightValue(8, 256, 8));
        RegionSnapshotWorld snapshot = source.captureAt(255);
        assertEquals(14, snapshot.getBlockLightValue(8, 255, 8));
        assertEquals(0, snapshot.getBlockLightValue(8, 256, 8));
    }

    private static EntitySnowball snowball(World world) {
        EntitySnowball entity = new EntitySnowball(world);
        entity.setPosition(8.5, 64, 8.5);
        return entity;
    }

    /** Supplies one in-memory chunk. Every light query runs Minecraft's World and Chunk implementations. */
    private static final class CaptureWorld extends World {

        private static final Block AIR = new Block(Material.air) {};
        private static final Block SLAB = new BlockSlab(false, Material.rock) {

            @Override
            public boolean getUseNeighborBrightness() {
                return true;
            }

            @Override
            public String func_150002_b(int metadata) {
                return "slab";
            }
        };
        private static final WorldSettings SETTINGS = new WorldSettings(
            0L,
            WorldSettings.GameType.SURVIVAL,
            false,
            false,
            WorldType.DEFAULT);

        final Chunk chunk = new Chunk(this, 0, 0);
        int slabY = -1;

        CaptureWorld(boolean hasNoSky) {
            super(new SaveHandlerMP(), "Light source", provider(hasNoSky), SETTINGS, new Profiler());
            provider.registerWorld(this);
        }

        RegionSnapshotWorld captureAt(int y) {
            BlockPosition point = new BlockPosition(8, y, 8);
            RegionSnapshot scene = RegionSnapshot.capture(this, new RegionSelection(0, point, point));
            return new RegionSnapshotWorld(
                provider(provider.hasNoSky),
                SETTINGS,
                scene,
                RegionLightingProfile.WORLD,
                Collections.emptyMap());
        }

        private static WorldProviderSurface provider(boolean hasNoSky) {
            WorldProviderSurface provider = new WorldProviderSurface() {

                @Override
                protected void registerWorldChunkManager() {}
            };
            provider.hasNoSky = hasNoSky;
            return provider;
        }

        @Override
        protected boolean chunkExists(int x, int z) {
            return x == 0 && z == 0;
        }

        @Override
        public Chunk getChunkFromChunkCoords(int x, int z) {
            if (!chunkExists(x, z)) throw new AssertionError("Unexpected chunk " + x + ", " + z);
            return chunk;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return x == 8 && y == slabY && z == 8 ? SLAB : AIR;
        }

        @Override
        public BiomeGenBase getBiomeGenForCoords(int x, int z) {
            return BiomeGenBase.plains;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            throw new AssertionError("Unexpected chunk provider request");
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public Entity getEntityByID(int entityId) {
            return null;
        }
    }
}
