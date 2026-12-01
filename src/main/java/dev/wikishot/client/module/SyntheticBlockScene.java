package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * An immutable {@link BlockScene} assembled by a module instead of captured from the live world.
 *
 * <p>
 * The content is whatever an {@link EffectPreviewWorld} ended up holding: native blocks, their metadata and the
 * NBT of the TileEntities those blocks created for themselves. From here on it is indistinguishable from an
 * imported region, which is the point — one renderer, one set of face rules, one TESR isolation policy.
 * </p>
 *
 * <p>
 * Two things differ from a captured region, both deliberate:
 * </p>
 *
 * <ul>
 * <li>Light, power, biome and world time are fixed constants rather than sampled world data. A scene that was
 * never in a world has no light to sample, and a constant is also what makes two exports comparable.</li>
 * <li>{@link #prepareFrame(List)} re-applies the frozen TileEntity NBT before every frame. Several native effect
 * renderers advance their own TileEntity's animation fields while drawing it, so without this the scene would
 * drift with wall-clock time and two exports at identical settings would not match.</li>
 * </ul>
 *
 * <p>
 * The per-frame re-freeze is <em>selective</em>, because it costs one {@code readFromNBT} per TileEntity per
 * frame: negligible for a handful of animated effect carriers, ruinous for a machine structure holding hundreds
 * of GregTech TileEntities whose {@code readFromNBT} rebuilds a whole MetaTileEntity. Three answers are
 * available, and a scene picks the one that matches what it holds:
 * </p>
 *
 * <ul>
 * <li><b>Everything</b> — the lab's effect-only scenes, which are a carrier and nothing else.</li>
 * <li><b>Nothing</b> — a stopped machine structure, where no TileEntity advances itself while being drawn.</li>
 * <li><b>A named set of positions</b> — a running machine: the effect carriers the installed effect declared,
 * and not one block of the structure around them.</li>
 * </ul>
 */
final class SyntheticBlockScene implements BlockScene {

    private static final int FULL_BRIGHTNESS = 0x00F000F0;
    private static final int WORLD_HEIGHT = 256;

    private final String sceneId;
    private final int minimumX;
    private final int minimumY;
    private final int minimumZ;
    private final int maximumX;
    private final int maximumY;
    private final int maximumZ;
    private final Map<BlockPosition, Block> blocks;
    private final Map<BlockPosition, Integer> metadata;
    private final Map<BlockPosition, NBTTagCompound> frozenTileEntities;
    private final List<RegionTileEntitySnapshot> tileEntities;
    private final Bounds3d renderBounds;
    private final List<String> debugLines;
    private final boolean refreezeEverything;
    private final Set<BlockPosition> refreezePositions;
    private int frameFreezeFailures;
    private boolean warnedFreezeFailure;

    SyntheticBlockScene(String sceneId, BlockPosition minimum, BlockPosition maximum, Map<BlockPosition, Block> blocks,
        Map<BlockPosition, Integer> metadata, Map<BlockPosition, NBTTagCompound> frozenTileEntities,
        Bounds3d renderBounds, List<String> debugLines) {
        this(sceneId, minimum, maximum, blocks, metadata, frozenTileEntities, renderBounds, debugLines, true);
    }

    SyntheticBlockScene(String sceneId, BlockPosition minimum, BlockPosition maximum, Map<BlockPosition, Block> blocks,
        Map<BlockPosition, Integer> metadata, Map<BlockPosition, NBTTagCompound> frozenTileEntities,
        Bounds3d renderBounds, List<String> debugLines, boolean refreezeEachFrame) {
        this(
            sceneId,
            minimum,
            maximum,
            blocks,
            metadata,
            frozenTileEntities,
            renderBounds,
            debugLines,
            refreezeEachFrame,
            Collections.<BlockPosition>emptySet());
    }

    /**
     * The selective form: only {@code refreezePositions} are restored before each frame.
     *
     * @param refreezeEverything when true the set is ignored and every frozen TileEntity is restored, which is
     *                           what an effect-only scene wants and what a machine structure must never ask for
     */
    SyntheticBlockScene(String sceneId, BlockPosition minimum, BlockPosition maximum, Map<BlockPosition, Block> blocks,
        Map<BlockPosition, Integer> metadata, Map<BlockPosition, NBTTagCompound> frozenTileEntities,
        Bounds3d renderBounds, List<String> debugLines, boolean refreezeEverything,
        Collection<BlockPosition> refreezePositions) {
        this.refreezeEverything = refreezeEverything;
        this.refreezePositions = Collections.unmodifiableSet(
            refreezePositions == null ? new LinkedHashSet<BlockPosition>() : new LinkedHashSet<>(refreezePositions));
        this.sceneId = sceneId;
        this.minimumX = Math.min(minimum.x, maximum.x);
        this.minimumY = Math.min(minimum.y, maximum.y);
        this.minimumZ = Math.min(minimum.z, maximum.z);
        this.maximumX = Math.max(minimum.x, maximum.x);
        this.maximumY = Math.max(minimum.y, maximum.y);
        this.maximumZ = Math.max(minimum.z, maximum.z);
        this.blocks = Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
        this.metadata = Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
        Map<BlockPosition, NBTTagCompound> frozen = new LinkedHashMap<>();
        List<RegionTileEntitySnapshot> snapshots = new ArrayList<>();
        for (Map.Entry<BlockPosition, NBTTagCompound> entry : frozenTileEntities.entrySet()) {
            BlockPosition position = entry.getKey();
            NBTTagCompound nbt = (NBTTagCompound) entry.getValue()
                .copy();
            frozen.put(position, nbt);
            // No transient render state: a synthetic scene is built in an isolated world that never received a
            // packet, so there is no client-only state to carry -- unlike a captured region, where the live tile
            // has been rendering from one all along.
            snapshots.add(new RegionTileEntitySnapshot(position, containsContent(position), nbt, null));
        }
        this.frozenTileEntities = Collections.unmodifiableMap(frozen);
        this.tileEntities = Collections.unmodifiableList(snapshots);
        this.renderBounds = renderBounds;
        this.debugLines = Collections.unmodifiableList(new ArrayList<>(debugLines));
    }

    @Override
    public String sceneId() {
        return sceneId;
    }

    /**
     * The overworld provider. The scene never reads dimension-specific data; this only decides which
     * {@link net.minecraft.world.WorldProvider} the TESR-facing world is built from, and dimension 0 is the one
     * guaranteed to exist on every client.
     */
    @Override
    public int dimensionId() {
        return 0;
    }

    @Override
    public int contentMinimumX() {
        return minimumX;
    }

    @Override
    public int contentMinimumY() {
        return minimumY;
    }

    @Override
    public int contentMinimumZ() {
        return minimumZ;
    }

    @Override
    public int contentMaximumX() {
        return maximumX;
    }

    @Override
    public int contentMaximumY() {
        return maximumY;
    }

    @Override
    public int contentMaximumZ() {
        return maximumZ;
    }

    @Override
    public Block block(int x, int y, int z) {
        Block block = blocks.get(new BlockPosition(x, y, z));
        return block == null ? Blocks.air : block;
    }

    @Override
    public List<BlockPosition> previewPositions() {
        List<BlockPosition> positions = new ArrayList<>();
        for (Map.Entry<BlockPosition, Block> entry : blocks.entrySet()) {
            Block block = entry.getValue();
            if (containsContent(entry.getKey()) && block != null && block != Blocks.air) positions.add(entry.getKey());
        }
        positions.sort(
            Comparator.comparingInt((BlockPosition p) -> p.y)
                .thenComparingInt(p -> p.z)
                .thenComparingInt(p -> p.x));
        return positions;
    }

    @Override
    public int metadata(int x, int y, int z) {
        Integer value = metadata.get(new BlockPosition(x, y, z));
        return value == null ? 0 : value.intValue();
    }

    @Override
    public int rawBrightness(int x, int y, int z) {
        return FULL_BRIGHTNESS;
    }

    @Override
    public int power(int x, int y, int z, int direction) {
        return 0;
    }

    @Override
    public BiomeGenBase biome(int x, int z) {
        return BiomeGenBase.plains;
    }

    @Override
    public int worldHeight() {
        return WORLD_HEIGHT;
    }

    /** Fixed, so any renderer that derives an animation phase from world time produces the same frame twice. */
    @Override
    public long worldTime() {
        return 0L;
    }

    @Override
    public boolean containsHalo(int x, int y, int z) {
        return x >= minimumX - 1 && x <= maximumX + 1
            && y >= minimumY - 1
            && y <= maximumY + 1
            && z >= minimumZ - 1
            && z <= maximumZ + 1;
    }

    @Override
    public boolean containsContent(int x, int y, int z) {
        return x >= minimumX && x <= maximumX && y >= minimumY && y <= maximumY && z >= minimumZ && z <= maximumZ;
    }

    private boolean containsContent(BlockPosition position) {
        return containsContent(position.x, position.y, position.z);
    }

    @Override
    public List<RegionTileEntitySnapshot> tileEntities() {
        return tileEntities;
    }

    @Override
    public Bounds3d renderBounds() {
        return renderBounds;
    }

    @Override
    public List<String> debugLines() {
        List<String> lines = new ArrayList<>(debugLines);
        lines.add(
            "Scene: blocks=" + blocks.size()
                + ", tileNBT="
                + tileEntities.size()
                + ", box=("
                + minimumX
                + ","
                + minimumY
                + ","
                + minimumZ
                + ")-("
                + maximumX
                + ","
                + maximumY
                + ","
                + maximumZ
                + ")"
                + ", refrozenPerFrame="
                + (refreezeEverything ? "all" : Integer.toString(refreezePositions.size()))
                + (frameFreezeFailures > 0 ? ", freezeFailures=" + frameFreezeFailures : ""));
        return Collections.unmodifiableList(lines);
    }

    /**
     * Restores every live TileEntity to the state the provider froze.
     *
     * <p>
     * A failure here degrades the frame's determinism, not the frame: the TileEntity keeps whatever state it
     * drifted to and still draws. It is logged once so a misbehaving {@code readFromNBT} cannot fill the log at
     * frame rate.
     * </p>
     */
    @Override
    public void prepareFrame(List<TileEntity> contentTileEntities) {
        if (!refreezeEverything && refreezePositions.isEmpty()) return;
        for (TileEntity tileEntity : contentTileEntities) {
            BlockPosition position = new BlockPosition(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord);
            if (!refreezeEverything && !refreezePositions.contains(position)) continue;
            NBTTagCompound frozen = frozenTileEntities.get(position);
            if (frozen == null) continue;
            try {
                tileEntity.readFromNBT((NBTTagCompound) frozen.copy());
            } catch (RuntimeException | LinkageError failure) {
                frameFreezeFailures++;
                if (!warnedFreezeFailure) {
                    warnedFreezeFailure = true;
                    WikiShot.LOG.warn(
                        "Synthetic scene could not re-freeze a TileEntity, animation may drift between frames: "
                            + "subject={}, stage=freeze, class={}, pos=({},{},{})",
                        sceneId,
                        tileEntity.getClass()
                            .getName(),
                        tileEntity.xCoord,
                        tileEntity.yCoord,
                        tileEntity.zCoord,
                        failure);
                }
            }
        }
    }
}
