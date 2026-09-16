package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * The bounded, isolated place where one subject's native effect carrier is brought into existence.
 *
 * <p>
 * A provider never touches the client world. It is handed this harness, which owns a private
 * {@link EffectPreviewWorld}, and everything it does goes through here so that four properties hold for every
 * subject regardless of which mod it belongs to:
 * </p>
 *
 * <ul>
 * <li><b>Isolation.</b> The only world a provider can reach is the throwaway one. There is no energy network, no
 * real chunk, no player inventory and no save file behind it.</li>
 * <li><b>Boundedness.</b> Block writes and TileEntity freezes are counted against hard budgets, and the harness
 * never ticks anything, so a provider cannot spin or allocate without limit.</li>
 * <li><b>Native construction.</b> {@link #place} asks the block for its own TileEntity; WikiShot never
 * constructs an effect carrier itself.</li>
 * <li><b>Traceability.</b> Every step names a stage, and a failure is reported with that stage, so a broken
 * subject says where it broke instead of only that it broke.</li>
 * </ul>
 *
 * <p>
 * The harness is deliberately a one-shot object: it is created for one activation, produces one
 * {@link SyntheticBlockScene}, and is closed. Nothing survives it.
 * </p>
 */
final class PreviewActivationHarness implements AutoCloseable {

    static final String STAGE_CATALOG = "catalog";
    static final String STAGE_RESOLVE_NATIVE = "resolve-native";
    static final String STAGE_PLACE_EFFECT_BLOCK = "place-effect-block";
    static final String STAGE_DISCOVER_EFFECT_CARRIER = "discover-effect-carrier";
    static final String STAGE_FREEZE = "freeze";
    static final String STAGE_PREPARE_SESSION = "prepare-session";

    private static final int MAX_BLOCK_WRITES = 4_096;
    private static final int MAX_FROZEN_TILE_ENTITIES = 64;

    private final String subjectId;
    private final EffectPreviewWorld world;
    private final Map<BlockPosition, NBTTagCompound> frozen = new LinkedHashMap<>();
    private final List<String> notes = new ArrayList<>();
    private final long started = System.nanoTime();
    private String stage = STAGE_CATALOG;
    private boolean compatibilityAdapterUsed;
    private boolean closed;

    PreviewActivationHarness(String subjectId, World source) {
        if (subjectId == null || source == null) {
            throw new IllegalArgumentException("Subject id and a source world are required");
        }
        this.subjectId = subjectId;
        this.world = new EffectPreviewWorld(source, "WikiShot effect lab: " + subjectId, MAX_BLOCK_WRITES);
    }

    String subjectId() {
        return subjectId;
    }

    String stage() {
        return stage;
    }

    void stage(String nextStage) {
        this.stage = nextStage;
    }

    /** Records that a subject needed a compatibility access path, so the summary can say so honestly. */
    void noteCompatibilityAdapter(String detail) {
        compatibilityAdapterUsed = true;
        notes.add("compat: " + detail);
    }

    void note(String detail) {
        notes.add(detail);
    }

    boolean usedCompatibilityAdapter() {
        return compatibilityAdapterUsed;
    }

    World world() {
        return world;
    }

    /**
     * Places one native block and lets it build its own TileEntity.
     *
     * @return the TileEntity the block created, or {@code null} when the block has none
     */
    TileEntity place(int x, int y, int z, Block block, int meta) {
        ensureOpen();
        if (block == null) throw new IllegalArgumentException("A block is required at (" + x + "," + y + "," + z + ")");
        world.setBlock(x, y, z, block, meta, 0);
        return world.getTileEntity(x, y, z);
    }

    /**
     * Applies a provider's fixed display state to a native TileEntity, through the TileEntity's own NBT contract.
     *
     * <p>
     * The round trip is the point. The overrides are merged into the NBT the TileEntity just produced for
     * itself, handed back to its own {@code readFromNBT}, and then read out again: what the scene stores is
     * therefore whatever the native TileEntity made of the request, not what WikiShot hoped it would make. A
     * field the TileEntity ignores, clamps or derives shows up here rather than at draw time, and no private
     * field is ever written.
     * </p>
     */
    void freeze(TileEntity tileEntity, NBTTagCompound overrides) {
        ensureOpen();
        if (tileEntity == null) throw new IllegalArgumentException("A TileEntity is required to freeze");
        if (frozen.size() >= MAX_FROZEN_TILE_ENTITIES) {
            throw new IllegalStateException(
                "Subject " + subjectId + " tried to freeze more than " + MAX_FROZEN_TILE_ENTITIES + " TileEntities");
        }
        NBTTagCompound nbt = new NBTTagCompound();
        tileEntity.writeToNBT(nbt);
        if (overrides != null) {
            for (String name : overrides.func_150296_c()) {
                NBTBase value = overrides.getTag(name);
                if (value != null) nbt.setTag(name, value.copy());
            }
        }
        tileEntity.readFromNBT(nbt);
        NBTTagCompound canonical = new NBTTagCompound();
        tileEntity.writeToNBT(canonical);
        if (canonical.getString("id")
            .isEmpty()) {
            throw new IllegalStateException(
                "TileEntity " + tileEntity.getClass()
                    .getName() + " is not registered with GameRegistry, so its state cannot be restored");
        }
        frozen.put(new BlockPosition(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord), canonical);
    }

    int frozenTileEntityCount() {
        return frozen.size();
    }

    int blockWrites() {
        return world.blockWrites();
    }

    /**
     * Turns everything placed so far into the immutable scene the renderer consumes.
     *
     * @param minimum      inclusive lower corner of the drawn content box
     * @param maximum      inclusive upper corner of the drawn content box
     * @param renderBounds model-space bounds for the camera, already relative to {@code minimum}
     */
    SyntheticBlockScene build(BlockPosition minimum, BlockPosition maximum, Bounds3d renderBounds,
        String nativeRendererName) {
        ensureOpen();
        stage(STAGE_PREPARE_SESSION);
        Map<BlockPosition, Block> blocks = new LinkedHashMap<>();
        Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
        for (Map.Entry<BlockPosition, Block> entry : world.placedBlocks()
            .entrySet()) {
            BlockPosition position = entry.getKey();
            blocks.put(position, entry.getValue());
            metadata.put(position, Integer.valueOf(world.metadataOf(position)));
        }
        List<String> debugLines = new ArrayList<>();
        debugLines.add(
            "Effect: renderer=" + nativeRendererName
                + ", carriers="
                + frozen.size()
                + ", compat="
                + compatibilityAdapterUsed
                + ", initMs="
                + String.format(Locale.ROOT, "%.3f", (System.nanoTime() - started) / 1_000_000.0D));
        for (String note : notes) debugLines.add("Effect note: " + note);
        SyntheticBlockScene scene = new SyntheticBlockScene(
            subjectId,
            minimum,
            maximum,
            blocks,
            metadata,
            frozen,
            renderBounds,
            debugLines);
        WikiShot.LOG.info(
            "GT multiblock effect prepared: module={}, subject={}, stage={}, structureBlocks={}, tileEntities={}, "
                + "effectCarriers={}, renderer={}, bounds=({},{},{})-({},{},{}), compatibilityAdapter={}, initMs={}",
            MultiblockEffectLabModule.ID,
            subjectId,
            stage,
            blocks.size(),
            world.placedTileEntities()
                .size(),
            frozen.size(),
            nativeRendererName,
            decimal(renderBounds.minX),
            decimal(renderBounds.minY),
            decimal(renderBounds.minZ),
            decimal(renderBounds.maxX),
            decimal(renderBounds.maxY),
            decimal(renderBounds.maxZ),
            compatibilityAdapterUsed,
            String.format(Locale.ROOT, "%.3f", (System.nanoTime() - started) / 1_000_000.0D));
        return scene;
    }

    List<String> notes() {
        return Collections.unmodifiableList(notes);
    }

    @Override
    public void close() {
        closed = true;
        frozen.clear();
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Preview activation harness for " + subjectId + " is closed");
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
