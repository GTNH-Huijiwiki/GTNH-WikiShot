package dev.wikishot.client.module;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.SaveHandlerMP;

import dev.wikishot.client.render.RenderClock;
import dev.wikishot.selection.BlockPosition;

/** Minimal read-only World facade for TESRs. It only exposes data frozen in one {@link BlockScene}. */
final class RegionSnapshotWorld extends World {

    private final BlockScene scene;
    private final RegionLightingProfile lighting;
    private final Map<BlockPosition, TileEntity> tileEntities;

    RegionSnapshotWorld(World source, BlockScene scene, RegionLightingProfile lighting,
        Map<BlockPosition, TileEntity> tileEntities) {
        super(
            new SaveHandlerMP(),
            "WikiShot Snapshot",
            snapshotProvider(scene.dimensionId()),
            new WorldSettings(source.getWorldInfo()),
            new Profiler());
        this.scene = scene;
        this.lighting = lighting;
        this.tileEntities = tileEntities;
        this.isRemote = true;
        this.provider.registerWorld(this);
        this.chunkProvider = createChunkProvider();
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        return scene.block(x, y, z);
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        return scene.metadata(x, y, z);
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return tileEntities.get(new BlockPosition(x, y, z));
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minimumBlockLight) {
        return lighting.applyPackedBrightness(scene.rawBrightness(x, y, z), minimumBlockLight);
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int direction) {
        return scene.power(x, y, z, direction);
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return scene.biome(x, z);
    }

    @Override
    public boolean blockExists(int x, int y, int z) {
        return scene.containsHalo(x, y, z);
    }

    @Override
    public int getHeight() {
        return scene.worldHeight();
    }

    @Override
    public long getWorldTime() {
        return scene.worldTime();
    }

    /**
     * The other clock, and the one {@code TileEntityBeaconRenderer} reads to scroll a beam.
     *
     * <p>
     * {@code World} answers this from the {@code WorldInfo} the snapshot inherited from the live client world, so
     * without this override it advances while the preview is open. A scene that names a fixed total time gets it;
     * anything else keeps the inherited value exactly as it was, so no existing picture changes.
     * </p>
     */
    @Override
    public long getTotalWorldTime() {
        long frozen = scene.frozenTotalWorldTime();
        if (frozen >= 0L) return frozen;
        return RenderClock.isHeld() ? RenderClock.worldTime() : super.getTotalWorldTime();
    }

    @Override
    protected IChunkProvider createChunkProvider() {
        return new UnsupportedChunkProvider("WikiShot snapshot world");
    }

    @Override
    protected int func_152379_p() {
        return 0;
    }

    @Override
    public Entity getEntityByID(int entityId) {
        return null;
    }

    private static WorldProvider snapshotProvider(int dimensionId) {
        WorldProvider provider = WorldProvider.getProviderForDimension(dimensionId);
        if (provider == null) throw new IllegalStateException("No WorldProvider for snapshot dimension " + dimensionId);
        return provider;
    }

}
