package dev.wikishot.client.module;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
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

    private static final int WORLD_BORDER = 30000000;

    private final BlockScene scene;
    private final RegionLightingProfile lighting;
    private final int uncapturedLight;
    private final Map<BlockPosition, TileEntity> tileEntities;

    RegionSnapshotWorld(World source, BlockScene scene, RegionLightingProfile lighting,
        Map<BlockPosition, TileEntity> tileEntities) {
        this(
            snapshotProvider(scene.dimensionId()),
            new WorldSettings(source.getWorldInfo()),
            scene,
            lighting,
            tileEntities);
    }

    RegionSnapshotWorld(WorldProvider provider, WorldSettings settings, BlockScene scene,
        RegionLightingProfile lighting, Map<BlockPosition, TileEntity> tileEntities) {
        super(new SaveHandlerMP(), "WikiShot Snapshot", provider, settings, new Profiler());
        this.scene = scene;
        this.lighting = lighting;
        this.tileEntities = tileEntities;
        this.isRemote = true;
        this.skylightSubtracted = lighting.nativeLightmap ? scene.skylightSubtracted() : 0;
        this.provider.registerWorld(this);
        this.uncapturedLight = RegionLightSample.uniform(provider.hasNoSky ? 0 : 15, 0, scene.skylightSubtracted());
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
        return lighting.applyPackedBrightness(sampledBrightness(x, y, z), minimumBlockLight);
    }

    @Override
    public int getSkyBlockTypeBrightness(EnumSkyBlock type, int x, int y, int z) {
        return lightChannel(sampledBrightness(x, y, z), type);
    }

    @Override
    public int getSavedLightValue(EnumSkyBlock type, int x, int y, int z) {
        // Vanilla returns the channel default for a missing column, even in dimensions without a sky.
        if (!blockExists(x, 0, z)) return type.defaultLightValue;
        int sampleY = Math.max(0, Math.min(y, getHeight() - 1));
        return RegionLightSample.saved(lightSample(x, sampleY, z), type);
    }

    @Override
    public int getBlockLightValue_do(int x, int y, int z, boolean useNeighborBrightness) {
        if (!insideWorldBorder(x, z)) return 15;
        if (y < 0) return 0;
        int sampleY = Math.min(y, getHeight() - 1);
        // Above the world vanilla checks air for neighbor brightness, then clamps the direct lookup to the top cell.
        int level = RegionLightSample.scalar(lightSample(x, sampleY, z), useNeighborBrightness && y == sampleY);
        return lighting.applyScalarBrightness(level);
    }

    @Override
    public int getFullBlockLightValue(int x, int y, int z) {
        if (y < 0) return 0;
        return lighting.applyScalarBrightness(RegionLightSample.full(lightSample(x, Math.min(y, getHeight() - 1), z)));
    }

    private int sampledBrightness(int x, int y, int z) {
        int packed = RegionLightSample.lightmap(lightSample(x, Math.max(0, y), z));
        return provider.hasNoSky ? packed & 0xF0 : packed;
    }

    private int lightSample(int x, int y, int z) {
        return y < getHeight() && insideWorldBorder(x, z) && scene.containsHalo(x, y, z) ? scene.lightSample(x, y, z)
            : uncapturedLight;
    }

    private static int lightChannel(int packed, EnumSkyBlock type) {
        return (packed >>> (type == EnumSkyBlock.Sky ? 20 : 4)) & 15;
    }

    private static boolean insideWorldBorder(int x, int z) {
        return x >= -WORLD_BORDER && x < WORLD_BORDER && z >= -WORLD_BORDER && z < WORLD_BORDER;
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
        // Vanilla entities probe at y=0 to check the column before sampling light at their actual height.
        return y >= 0 && y < getHeight()
            && insideWorldBorder(x, z)
            && scene.containsHalo(x, scene.contentMinimumY(), z);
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
