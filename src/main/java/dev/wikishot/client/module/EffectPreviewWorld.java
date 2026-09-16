package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.SaveHandlerMP;

import dev.wikishot.selection.BlockPosition;

/**
 * A writable, chunkless, non-ticking World that exists only so native blocks can build their own TileEntities.
 *
 * <p>
 * Every cell lives in a plain map. There is no chunk, no save handler that writes anything, no light engine, no
 * entity list and no tick. Placing a block calls the block's own {@code createTileEntity} exactly as a real world
 * would, which is the whole point: the effect carriers this module renders are produced by the mods' own code
 * rather than constructed by WikiShot.
 * </p>
 *
 * <p>
 * Everything that could escape the isolation is overridden to do nothing: neighbour notification, comparator
 * updates, render updates, light recalculation and entity updates. Nothing here can reach the client world, a
 * real chunk, an energy network or a save file, and {@link UnsupportedChunkProvider} turns an attempt to reach a
 * {@link net.minecraft.world.chunk.Chunk} into a loud exception instead of silent terrain.
 * </p>
 *
 * <p>
 * Compared with BlockRenderer6343's {@code TrackedDummyWorld}, which does the same job for NEI multiblock
 * previews, this world is deliberately narrower: it keeps a hard write budget, it never ray-traces, it tracks no
 * "changed" flag for an incremental build loop, and it is created and discarded per activation instead of living
 * as a static singleton. That independence is intentional — WikiShot must not gain a runtime dependency on an NEI
 * integration mod for a feature that only needs somewhere safe to put blocks.
 * </p>
 */
final class EffectPreviewWorld extends World {

    /** Sky and block light both at 15; scene lighting is applied later by the lighting profile. */
    private static final int FULL_BRIGHTNESS = 0x00F000F0;
    private static final int WORLD_HEIGHT = 256;

    private final Map<BlockPosition, Block> blocks = new LinkedHashMap<>();
    private final Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
    private final Map<BlockPosition, TileEntity> tiles = new LinkedHashMap<>();
    private final String owner;
    private final int blockWriteBudget;
    private int blockWrites;

    EffectPreviewWorld(World source, String owner, int blockWriteBudget) {
        super(
            new SaveHandlerMP(),
            "WikiShot Effect Lab",
            new WorldProviderSurface(),
            new WorldSettings(source.getWorldInfo()),
            new Profiler());
        this.owner = owner;
        this.blockWriteBudget = blockWriteBudget;
        this.provider.registerWorld(this);
        this.chunkProvider = createChunkProvider();
    }

    Map<BlockPosition, Block> placedBlocks() {
        return Collections.unmodifiableMap(blocks);
    }

    Map<BlockPosition, TileEntity> placedTileEntities() {
        return Collections.unmodifiableMap(tiles);
    }

    int blockWrites() {
        return blockWrites;
    }

    int metadataOf(BlockPosition position) {
        Integer value = metadata.get(position);
        return value == null ? 0 : value.intValue();
    }

    @Override
    public boolean setBlock(int x, int y, int z, Block block, int meta, int flags) {
        if (y < 0 || y >= WORLD_HEIGHT) return false;
        if (++blockWrites > blockWriteBudget) {
            throw new IllegalStateException(
                owner + " exceeded its isolated-world block write budget of " + blockWriteBudget);
        }
        BlockPosition position = new BlockPosition(x, y, z);
        TileEntity previous = tiles.remove(position);
        if (previous != null) previous.invalidate();
        if (block == null || block == Blocks.air) {
            blocks.remove(position);
            metadata.remove(position);
            return true;
        }
        blocks.put(position, block);
        metadata.put(position, Integer.valueOf(meta));
        createNativeTileEntity(position, block, meta);
        return true;
    }

    /**
     * Asks the block itself for its TileEntity, the way {@code Chunk.func_150807_a} does in a real world.
     *
     * <p>
     * {@code blockType} and {@code blockMetadata} are deliberately left at their defaults: {@code getBlockType()}
     * resolves them lazily from this world, which now answers for the position.
     * </p>
     */
    private void createNativeTileEntity(BlockPosition position, Block block, int meta) {
        if (!block.hasTileEntity(meta)) return;
        TileEntity tileEntity = block.createTileEntity(this, meta);
        if (tileEntity == null) return;
        tileEntity.setWorldObj(this);
        tileEntity.xCoord = position.x;
        tileEntity.yCoord = position.y;
        tileEntity.zCoord = position.z;
        tiles.put(position, tileEntity);
        tileEntity.validate();
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        Block block = blocks.get(new BlockPosition(x, y, z));
        return block == null ? Blocks.air : block;
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        return metadataOf(new BlockPosition(x, y, z));
    }

    @Override
    public boolean setBlockMetadataWithNotify(int x, int y, int z, int meta, int flags) {
        BlockPosition position = new BlockPosition(x, y, z);
        if (!blocks.containsKey(position)) return false;
        metadata.put(position, Integer.valueOf(meta));
        return true;
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return tiles.get(new BlockPosition(x, y, z));
    }

    @Override
    public void setTileEntity(int x, int y, int z, TileEntity tileEntity) {
        if (tileEntity == null) return;
        BlockPosition position = new BlockPosition(x, y, z);
        tileEntity.setWorldObj(this);
        tileEntity.xCoord = x;
        tileEntity.yCoord = y;
        tileEntity.zCoord = z;
        tiles.put(position, tileEntity);
        tileEntity.validate();
    }

    @Override
    public void removeTileEntity(int x, int y, int z) {
        TileEntity removed = tiles.remove(new BlockPosition(x, y, z));
        if (removed != null) removed.invalidate();
    }

    @Override
    public void addTileEntity(TileEntity tileEntity) {
        if (tileEntity != null) {
            setTileEntity(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord, tileEntity);
        }
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        Block block = getBlock(x, y, z);
        return block == Blocks.air || block.isAir(this, x, y, z);
    }

    @Override
    public boolean blockExists(int x, int y, int z) {
        return y >= 0 && y < WORLD_HEIGHT;
    }

    @Override
    public boolean checkChunksExist(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return true;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return BiomeGenBase.plains;
    }

    @Override
    public int getHeight() {
        return WORLD_HEIGHT;
    }

    @Override
    public int getActualHeight() {
        return WORLD_HEIGHT;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minimumBlockLight) {
        return FULL_BRIGHTNESS;
    }

    @Override
    public int getSkyBlockTypeBrightness(EnumSkyBlock type, int x, int y, int z) {
        return 15;
    }

    @Override
    public int getSavedLightValue(EnumSkyBlock type, int x, int y, int z) {
        return 15;
    }

    @Override
    public int getBlockLightValue(int x, int y, int z) {
        return 15;
    }

    @Override
    public int getFullBlockLightValue(int x, int y, int z) {
        return 15;
    }

    @Override
    public boolean canBlockSeeTheSky(int x, int y, int z) {
        return true;
    }

    @Override
    public int getPrecipitationHeight(int x, int z) {
        return 0;
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int direction) {
        return 0;
    }

    // ---- everything below is a deliberate no-op: nothing may escape the isolated world ----

    @Override
    public void markBlockForUpdate(int x, int y, int z) {}

    @Override
    public void markBlockRangeForRenderUpdate(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    @Override
    public void notifyBlockChange(int x, int y, int z, Block block) {}

    @Override
    public void notifyBlocksOfNeighborChange(int x, int y, int z, Block block) {}

    @Override
    public void notifyBlocksOfNeighborChange(int x, int y, int z, Block block, int side) {}

    @Override
    public boolean func_147451_t(int x, int y, int z) {
        return false;
    }

    @Override
    public boolean updateLightByType(EnumSkyBlock type, int x, int y, int z) {
        return false;
    }

    @Override
    public void updateEntities() {}

    @Override
    protected IChunkProvider createChunkProvider() {
        return new UnsupportedChunkProvider("WikiShot effect preview world");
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
