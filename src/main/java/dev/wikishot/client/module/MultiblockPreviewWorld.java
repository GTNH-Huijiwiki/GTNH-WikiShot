package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBeacon;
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
 * The writable, chunkless, non-ticking world a GregTech multiblock is actually built in.
 *
 * <p>
 * This is the formal module's own world, separate from the effect lab's {@link EffectPreviewWorld} on purpose.
 * Structure construction needs three things that world deliberately does not have: a
 * {@link WorldMutationJournal} so the survival build loop knows when to stop, item placement through
 * {@code ItemBlock.onItemUse} (which needs replaceable-air semantics, entity-collision checks that resolve to
 * "empty", and metadata writes), and a probe mode that measures a structure without paying for its TileEntities.
 * Bolting those onto the experiment's harness would widen a class whose narrowness is its main safety property.
 * </p>
 *
 * <p>
 * The isolation rules are the same and are enforced the same way: no chunk is ever served, every neighbour
 * notification, light update, render update and entity tick is a no-op, and there is no path from here to the
 * client world, an energy network or a save file. A build that tries to reach a real {@code Chunk} gets a loud
 * exception from {@link UnsupportedChunkProvider} rather than silent empty terrain.
 * </p>
 */
final class MultiblockPreviewWorld extends World {

    private static final int FULL_BRIGHTNESS = 0x00F000F0;
    private static final int WORLD_HEIGHT = 256;

    private final Map<BlockPosition, Block> blocks = new LinkedHashMap<>();
    private final Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
    private final Map<BlockPosition, TileEntity> tiles = new LinkedHashMap<>();
    private final WorldMutationJournal journal;
    /**
     * How many TileEntities this world will build for blocks that ask for one.
     *
     * <p>
     * A real build allows enough for the whole machine and treats an overflow as a failure, because a scene
     * missing hatches is a wrong scene. A measurement probe allows only a handful: it needs the controller's own
     * TileEntity to construct from, and nothing else, and refusing the rest is what makes a probe cheap. Most
     * ordinary block placement is unaffected, but a StructureLib element may verify its freshly-created
     * TileEntity and remove the block when it is missing. Capability probes that depend on such a block must opt
     * into the narrow exception they need instead of assuming the cheap world's final block map is complete.
     * </p>
     */
    private final int tileEntityBudget;
    private final boolean preserveBeaconTileEntities;
    private MultiblockPreviewPlayer previewActor;

    MultiblockPreviewWorld(World source, WorldMutationJournal journal, int tileEntityBudget) {
        this(source, journal, tileEntityBudget, false);
    }

    MultiblockPreviewWorld(World source, WorldMutationJournal journal, int tileEntityBudget,
        boolean preserveBeaconTileEntities) {
        super(
            new SaveHandlerMP(),
            "WikiShot Multiblock Preview",
            new WorldProviderSurface(),
            new WorldSettings(source.getWorldInfo()),
            new Profiler());
        this.journal = journal;
        this.tileEntityBudget = tileEntityBudget;
        this.preserveBeaconTileEntities = preserveBeaconTileEntities;
        this.provider.registerWorld(this);
        this.chunkProvider = createChunkProvider();
    }

    WorldMutationJournal journal() {
        return journal;
    }

    /**
     * The actor both placement paths build as.
     *
     * <p>
     * It is held here rather than passed around because StructureLib's survival environment keeps a reference to
     * it for the whole build, and the actor must not outlive the world it was created against.
     * </p>
     */
    void setPreviewActor(MultiblockPreviewPlayer actor) {
        this.previewActor = actor;
    }

    MultiblockPreviewPlayer previewActor() {
        return previewActor;
    }

    Map<BlockPosition, Block> placedBlocks() {
        return Collections.unmodifiableMap(blocks);
    }

    Map<BlockPosition, TileEntity> placedTileEntities() {
        return Collections.unmodifiableMap(tiles);
    }

    int metadataOf(BlockPosition position) {
        Integer value = metadata.get(position);
        return value == null ? 0 : value.intValue();
    }

    /** Order-independent fingerprint of everything currently placed; used to compare parameter values. */
    long contentFingerprint() {
        long total = blocks.size();
        for (Map.Entry<BlockPosition, Block> entry : blocks.entrySet()) {
            BlockPosition position = entry.getKey();
            total += WorldMutationJournal
                .fingerprint(position.x, position.y, position.z, entry.getValue(), metadataOf(position));
        }
        return total;
    }

    @Override
    public boolean setBlock(int x, int y, int z, Block block, int meta, int flags) {
        if (y < 0 || y >= WORLD_HEIGHT) {
            journal.recordRejectedWrite();
            return false;
        }
        journal.recordWrite();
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
     * Asks the block for its own TileEntity, exactly as {@code Chunk.func_150807_a} does in a real world.
     *
     * <p>
     * {@code blockType} and {@code blockMetadata} are left at their defaults so {@code getBlockType()} resolves
     * them lazily from this world, which now answers for the position. That matters for GregTech: a
     * {@code BaseMetaTileEntity} reads its own block back while it initialises.
     * </p>
     */
    private void createNativeTileEntity(BlockPosition position, Block block, int meta) {
        if (!block.hasTileEntity(meta)) return;
        // Some StructureLib elements place a TE block and immediately verify that its native TileEntity exists;
        // on failure they remove the block again. The ordinary cheap probes deliberately reject excess TEs, but
        // the beacon-capability probe must preserve beacon TEs or a large structure can erase every beacon before
        // it is scanned and permanently cache the false answer "no beam switch".
        if (tiles.size() >= tileEntityBudget && !(preserveBeaconTileEntities && block instanceof BlockBeacon)) {
            journal.recordTileEntityOverflow();
            return;
        }
        TileEntity tileEntity = block.createTileEntity(this, meta);
        if (tileEntity == null) return;
        tileEntity.setWorldObj(this);
        tileEntity.xCoord = position.x;
        tileEntity.yCoord = position.y;
        tileEntity.zCoord = position.z;
        tiles.put(position, tileEntity);
        tileEntity.validate();
        journal.recordTileEntity();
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
        Integer previous = metadata.put(position, Integer.valueOf(meta));
        if (previous == null || previous.intValue() != meta) journal.recordWrite();
        return true;
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return tiles.get(new BlockPosition(x, y, z));
    }

    @Override
    public void setTileEntity(int x, int y, int z, TileEntity tileEntity) {
        if (tileEntity == null) return;
        if (!tiles.containsKey(new BlockPosition(x, y, z)) && tiles.size() >= tileEntityBudget) {
            journal.recordTileEntityOverflow();
            return;
        }
        tileEntity.setWorldObj(this);
        tileEntity.xCoord = x;
        tileEntity.yCoord = y;
        tileEntity.zCoord = z;
        tiles.put(new BlockPosition(x, y, z), tileEntity);
        tileEntity.validate();
        journal.recordTileEntity();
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

    /**
     * Always false.
     *
     * <p>
     * This is what keeps {@code World.getEntitiesWithinAABBExcludingEntity} — reached from the entity-collision
     * check inside {@code ItemBlock.onItemUse} — from asking the chunk provider for a chunk. It skips every chunk
     * it cannot find and returns an empty list, which is exactly right for a world that has no entities.
     * </p>
     */
    @Override
    protected boolean chunkExists(int chunkX, int chunkZ) {
        return false;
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

    @Override
    public boolean spawnEntityInWorld(Entity entity) {
        return false;
    }

    // ---- everything below is a deliberate no-op: nothing may escape the isolated world ----

    /**
     * Dropped, because a static preview has no tick to run them on.
     *
     * <p>
     * Vanilla's base {@code World} already ignores scheduled updates — only {@code WorldServer} keeps a queue —
     * but they are overridden explicitly here so the intent is stated rather than inherited, and so a coremod
     * that reroutes the base implementation cannot quietly reach a chunk through it.
     * </p>
     */
    @Override
    public void scheduleBlockUpdate(int x, int y, int z, Block block, int delay) {
        journal.recordIgnoredUpdate();
    }

    @Override
    public void scheduleBlockUpdateWithPriority(int x, int y, int z, Block block, int delay, int priority) {
        journal.recordIgnoredUpdate();
    }

    @Override
    public void func_147446_b(int x, int y, int z, Block block, int delay, int priority) {
        journal.recordIgnoredUpdate();
    }

    /**
     * The frame that used to abort a structure build, and the reason this override exists.
     *
     * <p>
     * {@code TileEntity.markDirty()} calls this, and vanilla's implementation asks {@code blockExists} — which
     * this world answers truthfully for any in-range position — and then fetches the chunk to flag it modified.
     * There is no chunk here and there is nothing to persist, so marking one is meaningless; without this
     * override the fetch reached {@link UnsupportedChunkProvider} and threw.
     * </p>
     *
     * <p>
     * That is not a hypothetical: ProjectRed's {@code InstancedBlockTile.scheduleTick} calls
     * {@code markDirty()} from {@code TileLamp.validate()}, so every ProjectRed lamp a structure places went
     * through here. Overriding the scheduled-update methods alone would not have helped, because the throw was
     * never in one of them.
     * </p>
     */
    @Override
    public void markTileEntityChunkModified(int x, int y, int z, TileEntity tileEntity) {
        journal.recordIgnoredUpdate();
    }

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
    public void notifyBlockOfNeighborChange(int x, int y, int z, Block block) {
        journal.recordIgnoredUpdate();
    }

    /**
     * The comparator-update fan-out {@code markDirty()} performs after flagging the chunk.
     *
     * <p>
     * It walks all six neighbours and calls third-party {@code onNeighborChange}, which is exactly the kind of
     * live reaction this world exists to prevent: it is a notification about a change, not part of the structure
     * being built.
     * </p>
     */
    @Override
    public void func_147453_f(int x, int y, int z, Block block) {
        journal.recordIgnoredUpdate();
    }

    /**
     * Refused, so nothing a structure places ends up on a tick list this world will never service.
     *
     * <p>
     * The world's own map is the single record of what was placed; letting TileEntities accumulate in
     * {@code loadedTileEntityList} as well would only create a second, unmanaged reference to objects that are
     * discarded when the build finishes.
     * </p>
     */
    @Override
    public void func_147457_a(TileEntity tileEntity) {
        journal.recordIgnoredUpdate();
    }

    @Override
    public void func_147448_a(java.util.Collection<TileEntity> tileEntities) {
        journal.recordIgnoredUpdate();
    }

    @Override
    public void playSoundEffect(double x, double y, double z, String sound, float volume, float pitch) {}

    @Override
    public void playAuxSFX(int type, int x, int y, int z, int data) {}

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
        return new UnsupportedChunkProvider("WikiShot multiblock preview world");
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
