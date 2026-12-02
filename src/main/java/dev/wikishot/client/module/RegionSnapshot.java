package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.WikiShot;
import dev.wikishot.block.WikiShotBlocks;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelection;

/**
 * Immutable block, metadata, light, power and biome data captured from one selected cuboid and its one-block halo.
 *
 * <p>
 * This is the live-world producer of {@link BlockScene}; {@link SyntheticBlockScene} is the assembled one. The
 * interface is what lets both share one renderer, and the methods below are the capture-specific ones plus the
 * {@code BlockScene} view over exactly the same arrays.
 * </p>
 *
 * <p>
 * Selection anchors are the one block identity that does not survive capture: they are rewritten to air here, so
 * the snapshot describes the world as if the marker had never been placed.
 * </p>
 */
final class RegionSnapshot implements BlockScene {

    final RegionSelection selection;
    final int nonAirBlocks;
    final int tileEntityCount;
    final int tileEntityCaptureFailures;
    /** Entities stored as NBT, one per riding-chain root. */
    final int entityCount;
    /** Entities the world offered but vanilla or a mod refused to persist; reported, never silent. */
    final int entityCaptureFailures;
    final int anchorBlocks;
    final int extendedMetadataBlocks;
    final int maximumMetadata;
    final long worldTime;
    final long captureNanos;
    private final int minimumX;
    private final int minimumY;
    private final int minimumZ;
    private final int maximumX;
    private final int maximumY;
    private final int maximumZ;
    private final int sizeX;
    private final int sizeZ;
    private final int worldHeight;
    private final int skylightSubtracted;
    private final Block[] blocks;
    private final int[] metadata;
    private final int[] lightSamples;
    private final byte[] power;
    private final BiomeGenBase[] biomes;
    private final List<RegionTileEntitySnapshot> tileEntities;
    private final List<RegionEntitySnapshot> entities;

    RegionSnapshot(RegionSelection selection, int minimumX, int minimumY, int minimumZ, int maximumX, int maximumY,
        int maximumZ, int sizeX, int sizeZ, int worldHeight, int skylightSubtracted, Block[] blocks, int[] metadata,
        int[] lightSamples, byte[] power, BiomeGenBase[] biomes, List<RegionTileEntitySnapshot> tileEntities,
        List<RegionEntitySnapshot> entities, int nonAirBlocks, int tileEntityCount, int tileEntityCaptureFailures,
        int entityCaptureFailures, int anchorBlocks, int extendedMetadataBlocks, int maximumMetadata, long worldTime,
        long captureNanos) {
        this.selection = selection;
        this.minimumX = minimumX;
        this.minimumY = minimumY;
        this.minimumZ = minimumZ;
        this.maximumX = maximumX;
        this.maximumY = maximumY;
        this.maximumZ = maximumZ;
        this.sizeX = sizeX;
        this.sizeZ = sizeZ;
        this.worldHeight = worldHeight;
        this.skylightSubtracted = skylightSubtracted;
        this.blocks = blocks;
        this.metadata = metadata;
        this.lightSamples = lightSamples;
        this.power = power;
        this.biomes = biomes;
        this.tileEntities = Collections.unmodifiableList(new ArrayList<>(tileEntities));
        this.entities = Collections.unmodifiableList(new ArrayList<>(entities));
        this.entityCount = entities.size();
        this.entityCaptureFailures = entityCaptureFailures;
        this.nonAirBlocks = nonAirBlocks;
        this.tileEntityCount = tileEntityCount;
        this.tileEntityCaptureFailures = tileEntityCaptureFailures;
        this.anchorBlocks = anchorBlocks;
        this.extendedMetadataBlocks = extendedMetadataBlocks;
        this.maximumMetadata = maximumMetadata;
        this.worldTime = worldTime;
        this.captureNanos = captureNanos;
    }

    static RegionSnapshot capture(World world, RegionSelection selection) {
        if (world == null || selection == null) throw new IllegalArgumentException("World and selection are required");
        if (world.provider.dimensionId != selection.dimensionId) {
            throw new IllegalArgumentException(
                "Selection dimension " + selection.dimensionId + " does not match world " + world.provider.dimensionId);
        }
        // Pure arithmetic, before any array or NBT of this request exists. Preflight applies the very same
        // check, so the estimate the user confirmed and the allocation performed here cannot drift apart.
        RegionBudget.requireWithinHardLimits(selection);
        int worldHeight = world.getHeight();
        if (selection.minimum.y < 0 || selection.maximum.y >= worldHeight) {
            throw new IllegalArgumentException(
                "Selection Y range " + selection.minimum.y
                    + ".."
                    + selection.maximum.y
                    + " is outside world height 0.."
                    + (worldHeight - 1));
        }

        int minimumX = Math.addExact(selection.minimum.x, -1);
        int minimumY = selection.minimum.y - 1;
        int minimumZ = Math.addExact(selection.minimum.z, -1);
        int maximumX = Math.addExact(selection.maximum.x, 1);
        int maximumY = selection.maximum.y + 1;
        int maximumZ = Math.addExact(selection.maximum.z, 1);
        int sizeX = Math.toIntExact((long) maximumX - minimumX + 1L);
        int sizeY = Math.toIntExact((long) maximumY - minimumY + 1L);
        int sizeZ = Math.toIntExact((long) maximumZ - minimumZ + 1L);
        long haloCells = Math.multiplyExact(Math.multiplyExact((long) sizeX, sizeY), sizeZ);
        if (!world.checkChunksExist(minimumX, 0, minimumZ, maximumX, worldHeight - 1, maximumZ)) {
            throw new IllegalStateException("Selection or its one-block halo contains unloaded chunks");
        }

        long started = System.nanoTime();
        int cells = (int) haloCells;
        Block[] blocks = new Block[cells];
        // IBlockAccess metadata is an int. GTNH's extended-metadata patches use values above 255 (GT frames
        // additionally use bit 4096), so narrowing this snapshot to a byte changes block appearance.
        int[] metadata = new int[cells];
        int[] lightSamples = new int[cells];
        byte[] power = new byte[Math.multiplyExact(cells, 6)];
        BiomeGenBase[] biomes = new BiomeGenBase[Math.multiplyExact(sizeX, sizeZ)];
        List<RegionTileEntitySnapshot> tileEntities = new ArrayList<>();
        List<RegionEntitySnapshot> entities = new ArrayList<>();
        int entityFailures = 0;
        // Entities first, and before any of the per-cell arrays are filled: the budget check inside capture()
        // has to be able to refuse the request while the only allocation so far is the entity list itself.
        for (Entity root : RegionEntityCapture.collectRoots(world, selection)) {
            try {
                RegionEntitySnapshot captured = RegionEntityCapture.capture(root, selection, entities.size());
                if (captured == null) {
                    entityFailures++;
                    RegionEntityCapture.logCaptureFailure(
                        selection.toString(),
                        root,
                        "writeToNBTOptional refused it; the game would not persist this entity either",
                        null);
                    continue;
                }
                entities.add(captured);
            } catch (RegionBudgetExceededException budget) {
                // A hard limit is the one entity failure that is not survivable: it means the request itself is
                // too large, which is a property of the selection and not of one mob.
                throw budget;
            } catch (RuntimeException | LinkageError failure) {
                entityFailures++;
                RegionEntityCapture.logCaptureFailure(selection.toString(), root, "writeToNBT threw", failure);
            }
        }

        for (int z = minimumZ; z <= maximumZ; z++) {
            for (int x = minimumX; x <= maximumX; x++) {
                BiomeGenBase biome = world.getBiomeGenForCoords(x, z);
                biomes[(z - minimumZ) * sizeX + x - minimumX] = biome == null ? BiomeGenBase.plains : biome;
            }
        }

        int nonAir = 0;
        int contentTileEntities = 0;
        int tileEntityFailures = 0;
        int anchors = 0;
        int extendedMetadataBlocks = 0;
        int maximumMetadata = 0;
        for (int y = minimumY; y <= maximumY; y++) {
            for (int z = minimumZ; z <= maximumZ; z++) {
                for (int x = minimumX; x <= maximumX; x++) {
                    int index = ((y - minimumY) * sizeZ + z - minimumZ) * sizeX + x - minimumX;
                    if (y < 0 || y >= worldHeight) {
                        blocks[index] = Blocks.air;
                        lightSamples[index] = RegionLightSample.FULL_BRIGHT;
                        continue;
                    }
                    try {
                        Block block = world.getBlock(x, y, z);
                        if (block == null) block = Blocks.air;
                        lightSamples[index] = RegionLightSample.capture(world, block, x, y, z);
                        if (WikiShotBlocks.isSelectionAnchor(block)) {
                            // Selection anchors are a real-world aiming aid and nothing else. They are rewritten to
                            // a plain air cell here, at the snapshot boundary, so no later stage can tell them
                            // apart from air. Everything that follows this loop -- face culling, connected-texture
                            // and pane/liquid connection rules, smooth AO, translucent sorting, the non-air and
                            // TileEntity statistics -- reads only this snapshot, so skipping the anchor later, at
                            // draw time, would leave it influencing all of those. Metadata is left zero and power
                            // is left at its allocated zero, matching an ordinary air cell exactly; other blocks
                            // keep their full int metadata untouched.
                            blocks[index] = Blocks.air;
                            metadata[index] = 0;
                            anchors++;
                            continue;
                        }
                        blocks[index] = block;
                        metadata[index] = world.getBlockMetadata(x, y, z);
                        boolean air = block == Blocks.air || block.isAir(world, x, y, z);
                        if (!air) {
                            for (int direction = 0; direction < 6; direction++) {
                                power[index * 6 + direction] = (byte) world.isBlockProvidingPowerTo(x, y, z, direction);
                            }
                            if (contains(selection, x, y, z)) {
                                nonAir++;
                                if ((metadata[index] & ~0xFF) != 0) extendedMetadataBlocks++;
                                maximumMetadata = Math.max(maximumMetadata, metadata[index]);
                            }
                            TileEntity tileEntity = world.getTileEntity(x, y, z);
                            if (tileEntity != null) {
                                // Checked before the NBT copy: TileEntity NBT is the only unbounded allocation
                                // in a snapshot, so the cap has to stop the next copy rather than report after.
                                RegionBudget.requireTileEntityBudget(tileEntities.size());
                                try {
                                    NBTTagCompound nbt = new NBTTagCompound();
                                    tileEntity.writeToNBT(nbt);
                                    boolean content = contains(selection, x, y, z);
                                    // The live tile is only reachable here. Anything its renderer reads but its NBT
                                    // does not carry has to be taken now or not at all.
                                    TransientRenderState.Captured carried = TransientRenderState.Registry
                                        .capture(tileEntity);
                                    tileEntities.add(
                                        new RegionTileEntitySnapshot(
                                            new BlockPosition(x, y, z),
                                            content,
                                            nbt,
                                            carried));
                                    if (content) contentTileEntities++;
                                } catch (RuntimeException | LinkageError failure) {
                                    tileEntityFailures++;
                                    WikiShot.LOG.error(
                                        "Region TileEntity snapshot failed: stage=capture-tile-entity, class={}, "
                                            + "block={}, meta={}, pos=({},{},{})",
                                        tileEntity.getClass()
                                            .getName(),
                                        Block.blockRegistry.getNameForObject(block),
                                        metadata[index],
                                        x,
                                        y,
                                        z,
                                        failure);
                                }
                            }
                        }
                    } catch (RuntimeException | LinkageError failure) {
                        throw new IllegalStateException(
                            "Cannot snapshot block at (" + x + ',' + y + ',' + z + ")",
                            failure);
                    }
                }
            }
        }
        return new RegionSnapshot(
            selection,
            minimumX,
            minimumY,
            minimumZ,
            maximumX,
            maximumY,
            maximumZ,
            sizeX,
            sizeZ,
            worldHeight,
            world.skylightSubtracted,
            blocks,
            metadata,
            lightSamples,
            power,
            biomes,
            tileEntities,
            entities,
            nonAir,
            contentTileEntities,
            tileEntityFailures,
            entityFailures,
            anchors,
            extendedMetadataBlocks,
            maximumMetadata,
            world.getWorldTime(),
            System.nanoTime() - started);
    }

    @Override
    public Block block(int x, int y, int z) {
        int index = index(x, y, z);
        return index < 0 ? Blocks.air : blocks[index];
    }

    @Override
    public int metadata(int x, int y, int z) {
        int index = index(x, y, z);
        return index < 0 ? 0 : metadata[index];
    }

    @Override
    public int lightSample(int x, int y, int z) {
        int index = index(x, y, z);
        return index < 0 ? RegionLightSample.FULL_BRIGHT : lightSamples[index];
    }

    @Override
    public int power(int x, int y, int z, int direction) {
        int index = index(x, y, z);
        return index < 0 || direction < 0 || direction >= 6 ? 0 : power[index * 6 + direction] & 255;
    }

    @Override
    public BiomeGenBase biome(int x, int z) {
        if (x < minimumX || x > maximumX || z < minimumZ || z > maximumZ) return BiomeGenBase.plains;
        return biomes[(z - minimumZ) * sizeX + x - minimumX];
    }

    @Override
    public int worldHeight() {
        return worldHeight;
    }

    @Override
    public int skylightSubtracted() {
        return skylightSubtracted;
    }

    @Override
    public List<RegionTileEntitySnapshot> tileEntities() {
        return tileEntities;
    }

    @Override
    public List<RegionEntitySnapshot> entities() {
        return entities;
    }

    @Override
    public boolean containsHalo(int x, int y, int z) {
        return index(x, y, z) >= 0;
    }

    /** True when the position is part of the exported cuboid itself, excluding the one-block halo. */
    @Override
    public boolean containsContent(int x, int y, int z) {
        return contains(selection, x, y, z);
    }

    @Override
    public String sceneId() {
        return "current_region";
    }

    @Override
    public int dimensionId() {
        return selection.dimensionId;
    }

    @Override
    public int contentMinimumX() {
        return selection.minimum.x;
    }

    @Override
    public int contentMinimumY() {
        return selection.minimum.y;
    }

    @Override
    public int contentMinimumZ() {
        return selection.minimum.z;
    }

    @Override
    public int contentMaximumX() {
        return selection.maximum.x;
    }

    @Override
    public int contentMaximumY() {
        return selection.maximum.y;
    }

    @Override
    public int contentMaximumZ() {
        return selection.maximum.z;
    }

    @Override
    public long worldTime() {
        return worldTime;
    }

    @Override
    public Bounds3d renderBounds() {
        return new Bounds3d(0.0D, 0.0D, 0.0D, selection.sizeX, selection.sizeY, selection.sizeZ);
    }

    @Override
    public List<String> debugLines() {
        return Collections.unmodifiableList(
            Arrays.asList(
                "Region: volume=" + selection.volume
                    + ", nonAir="
                    + nonAirBlocks
                    + ", tileNBT="
                    + tileEntityCount
                    + ", entities="
                    + entityCount
                    + (entityCaptureFailures > 0 ? " (+" + entityCaptureFailures + " skipped)" : "")
                    + ", extMeta="
                    + extendedMetadataBlocks
                    + ", maxMeta="
                    + maximumMetadata
                    + ", snapshotMs="
                    + String.format(Locale.ROOT, "%.3f", captureNanos / 1_000_000.0D)));
    }

    private int index(int x, int y, int z) {
        if (x < minimumX || x > maximumX || y < minimumY || y > maximumY || z < minimumZ || z > maximumZ) {
            return -1;
        }
        return ((y - minimumY) * sizeZ + z - minimumZ) * sizeX + x - minimumX;
    }

    private static boolean contains(RegionSelection selection, int x, int y, int z) {
        return x >= selection.minimum.x && x <= selection.maximum.x
            && y >= selection.minimum.y
            && y <= selection.maximum.y
            && z >= selection.minimum.z
            && z <= selection.maximum.z;
    }
}
