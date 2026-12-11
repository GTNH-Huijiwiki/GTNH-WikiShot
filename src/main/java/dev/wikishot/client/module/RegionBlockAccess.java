package dev.wikishot.client.module;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizons.angelica.api.IBlockAccessExtended;

import dev.wikishot.selection.BlockPosition;

/**
 * Read-only IBlockAccess backed exclusively by one {@link BlockScene}; it never falls through to the live world.
 *
 * <p>
 * This is the <em>geometry</em> view handed to {@link net.minecraft.client.renderer.RenderBlocks}. Block identity
 * stops at the selection: a position in the one-block halo reports air. That is what turns the selection into a
 * standalone object, because every face-emitting path in {@code RenderBlocks} decides visibility with
 * {@code renderAllFaces || block.shouldSideBeRendered(blockAccess, neighbourX, neighbourY, neighbourZ, side)},
 * and every relevant {@code shouldSideBeRendered} implementation resolves that neighbour through
 * {@code getBlock} / {@code getBlockMetadata}:
 * </p>
 *
 * <ul>
 * <li>{@code Block} returns {@code !neighbour.isOpaqueCube()} — air exposes the face.</li>
 * <li>{@code BlockLiquid} culls only when the neighbour shares its material, so water-to-water faces disappear
 * while water-to-outside faces survive.</li>
 * <li>{@code BlockBreakable} (glass, stained glass, ice) culls only against an identical neighbour of identical
 * metadata.</li>
 * <li>{@code BlockPane} culls only against another pane of the same block.</li>
 * </ul>
 *
 * <p>
 * So the native rules cull shared faces <em>inside</em> the selection, and the air boundary keeps every cut face
 * on the outside — per face, with no block-id or mod-specific branch anywhere.
 * </p>
 *
 * <p>
 * Only block identity is scoped this way. Brightness, biome tint, redstone power and TileEntity lookups keep
 * reading the captured halo, so boundary face lighting, grass/water tint and TileEntity-driven textures are
 * unchanged. The separate {@link RegionSnapshotWorld} handed to TESRs also keeps the full halo view.
 * </p>
 *
 * <p>
 * It also answers <em>which world it is</em>, which is not a geometry question. Some third-party renderers keep
 * client-side state in a table indexed by the world instance and look it up by asking the block access they were
 * handed — GregTech's block renderer does exactly this for its overlay layer. Answering with the session's own
 * {@link RegionSnapshotWorld} is what lets such a renderer find the state that was registered against this scene,
 * and the answer has to be that <em>instance</em> and not an equivalent one: the table compares keys by identity,
 * so an equal-but-different world would be a silent miss and a picture missing its overlay.
 * </p>
 */
class RegionBlockAccess implements IBlockAccessExtended {

    private final BlockScene scene;
    private final RegionLightingProfile lighting;
    private final Map<BlockPosition, TileEntity> tileEntities;
    /** The one world this view is of, and the same instance every TileEntity in it was given. */
    private final RegionSnapshotWorld snapshotWorld;

    RegionBlockAccess(BlockScene scene, RegionLightingProfile lighting, Map<BlockPosition, TileEntity> tileEntities,
        RegionSnapshotWorld snapshotWorld) {
        this.scene = scene;
        this.lighting = lighting;
        this.tileEntities = tileEntities;
        this.snapshotWorld = snapshotWorld;
    }

    RegionBlockAccess(RegionBlockAccess other) {
        this(other.scene, other.lighting, other.tileEntities, other.snapshotWorld);
    }

    /**
     * The world this geometry view belongs to.
     *
     * <p>
     * Not consulted by anything that draws a face; it exists for renderers that keep per-world client state. The
     * instance returned is the session's own snapshot world, the same one handed to every TileEntity and to the
     * TESR dispatcher, never the live client world.
     * </p>
     */
    @Override
    public World getWorld() {
        return snapshotWorld;
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        return scene.containsContent(x, y, z) ? scene.block(x, y, z) : Blocks.air;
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
    public int getBlockMetadata(int x, int y, int z) {
        // Kept consistent with getBlock: BlockBreakable compares the neighbour metadata against the source block
        // metadata, so reporting halo metadata for a position that reports air would be self-contradictory.
        return scene.containsContent(x, y, z) ? scene.metadata(x, y, z) : 0;
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int direction) {
        return scene.power(x, y, z, direction);
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        Block block = getBlock(x, y, z);
        return block == Blocks.air || block.isAir(this, x, y, z);
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return scene.biome(x, z);
    }

    @Override
    public int getHeight() {
        return scene.worldHeight();
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean defaultValue) {
        Block block = getBlock(x, y, z);
        return block == Blocks.air ? false : block.isSideSolid(this, x, y, z, side);
    }
}
