package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.selection.BlockPosition;

/**
 * Everything a {@link MultiblockRunningEffect} is allowed to touch, and the record of what it touched.
 *
 * <p>
 * The structure is already standing in the isolated world when an effect receives one of these. That is the whole
 * difference from {@link PreviewActivationHarness}, which starts from an empty world: an installation is a
 * <em>mutation</em> of an existing build, applied once, before the single freeze that follows. There is no second
 * world, no second construct and no second scene, so the structure and its effect cannot disagree.
 * </p>
 *
 * <p>
 * Three things are recorded rather than done immediately, because the driver owns them:
 * </p>
 *
 * <ul>
 * <li><b>Per-frame refreeze positions.</b> Only the carriers an effect names are restored before every frame. A
 * machine structure holds hundreds of GregTech TileEntities whose {@code readFromNBT} rebuilds a whole
 * MetaTileEntity, and re-reading all of them at frame rate would be ruinous; re-reading three is free.</li>
 * <li><b>Render bounds.</b> The carriers here either report an infinite render bounding box or one hundreds of
 * blocks wide, so each effect declares a finite world-space box instead and the driver unions it with the
 * structure's.</li>
 * <li><b>Orientation.</b> {@link #facing()} is the single reading of the machine's structure frame, resolved once
 * and shared. An effect must derive every position and every rotation from it rather than reading the machine
 * again for itself, because two independent readings is exactly how a preview ends up with its structure facing
 * one way and its effect a quarter turn away.</li>
 * <li><b>Notes and stages.</b> A failure names the step, the controller, the carrier and the renderer, so a
 * broken effect says which link broke.</li>
 * </ul>
 */
final class MultiblockEffectInstallation {

    static final String STAGE_RESOLVE_EFFECT = "resolve-effect";
    static final String STAGE_PLACE_CARRIER = "place-effect-carrier";
    static final String STAGE_DISCOVER_CARRIER = "discover-effect-carrier";
    static final String STAGE_HIDE_STRUCTURE = "hide-running-structure";
    static final String STAGE_APPLY_EFFECT_STATE = "apply-effect-state";

    /**
     * Ceiling on per-frame refreeze positions.
     *
     * <p>
     * This is a performance contract, not a correctness one: it is what keeps requirement "only the carriers, not
     * the machine" from being quietly violated by an effect that names a whole structure piece. Exceeding it is a
     * failure rather than a silent truncation, because a truncated set would drift on exactly the frames nobody
     * is watching.
     * </p>
     */
    static final int MAX_REFREEZE_POSITIONS = 64;

    private final MultiblockPreviewWorld world;
    private final GtMultiblockAccess.Resolved access;
    private final GtMultiblockEntry entry;
    private final MultiblockStructureParameters parameters;
    private final Object controller;
    private final BlockPosition controllerPosition;
    private final ForgeDirection placedFacing;
    private PreviewStructureFacing facing;
    private final Set<BlockPosition> refreezePositions = new LinkedHashSet<>();
    private final Map<BlockPosition, String> carriers = new LinkedHashMap<>();
    private final List<String> notes = new ArrayList<>();
    private String stage = STAGE_RESOLVE_EFFECT;
    private boolean compatibilityAdapterUsed;
    private int hiddenBlocks;
    private double[] renderBounds;

    MultiblockEffectInstallation(MultiblockPreviewWorld world, GtMultiblockAccess.Resolved access,
        GtMultiblockEntry entry, MultiblockStructureParameters parameters, Object controller,
        BlockPosition controllerPosition, ForgeDirection placedFacing) {
        this.world = world;
        this.access = access;
        this.entry = entry;
        this.parameters = parameters;
        this.controller = controller;
        this.controllerPosition = controllerPosition;
        this.placedFacing = placedFacing;
    }

    /**
     * The machine's structure frame, read once.
     *
     * <p>
     * This is the same {@code getExtendedFacing()} StructureLib resolved every structure piece against while the
     * driver was building, so anything derived from it lands in the frame the structure is already standing in.
     * </p>
     */
    PreviewStructureFacing facing() {
        if (facing == null) facing = PreviewStructureFacing.of(controller, placedFacing);
        return facing;
    }

    GtMultiblockEntry entry() {
        return entry;
    }

    MultiblockStructureParameters parameters() {
        return parameters;
    }

    /** The live {@code IMetaTileEntity} the driver built the structure with. */
    Object controller() {
        return controller;
    }

    GtMultiblockAccess.Resolved access() {
        return access;
    }

    BlockPosition controllerPosition() {
        return controllerPosition;
    }

    MultiblockPreviewWorld world() {
        return world;
    }

    String stage() {
        return stage;
    }

    void stage(String nextStage) {
        this.stage = nextStage;
    }

    void note(String detail) {
        notes.add(detail);
    }

    /** Records that the effect had to reproduce a native code path instead of calling it. */
    void noteCompatibilityAdapter(String detail) {
        compatibilityAdapterUsed = true;
        notes.add("compat: " + detail);
    }

    boolean usedCompatibilityAdapter() {
        return compatibilityAdapterUsed;
    }

    List<String> notes() {
        return Collections.unmodifiableList(notes);
    }

    /** Places a native block and lets it build its own TileEntity, exactly as the structure itself does. */
    TileEntity place(int x, int y, int z, Block block, int meta) {
        if (block == null) throw new IllegalArgumentException("A block is required at (" + x + "," + y + "," + z + ")");
        world.setBlock(x, y, z, block, meta, 0);
        return world.getTileEntity(x, y, z);
    }

    /** Clears a position, including any TileEntity on it — the first step of the native renderer activation. */
    void clear(int x, int y, int z) {
        world.setBlock(x, y, z, net.minecraft.init.Blocks.air, 0, 0);
    }

    TileEntity tileEntityAt(int x, int y, int z) {
        return world.getTileEntity(x, y, z);
    }

    /** Every placed TileEntity whose class name matches, in placement order. */
    Map<BlockPosition, TileEntity> tileEntitiesOfClass(String className) {
        Map<BlockPosition, TileEntity> matches = new LinkedHashMap<>();
        for (Map.Entry<BlockPosition, TileEntity> tile : world.placedTileEntities()
            .entrySet()) {
            if (tile.getValue() == null) continue;
            if (className.equals(
                tile.getValue()
                    .getClass()
                    .getName())) {
                matches.put(tile.getKey(), tile.getValue());
            }
        }
        return matches;
    }

    /**
     * Runs one of the machine's own structure pieces over the world it is already standing in.
     *
     * <p>
     * This is how the running state hides what it replaces. GregTech and TecTech machines do it to themselves —
     * {@code MTEForgeOfGods.destroyFirstRing()} and {@code MTENanoForge.destroyRenderStruct()} are each a single
     * {@code buildPiece} call naming an {@code *_air} piece — so an effect does the same thing with the same
     * piece name and the same offsets rather than clearing a box or guessing which blocks looked like a ring.
     * </p>
     *
     * @return how many block writes the piece performed
     */
    int buildPiece(String pieceName, int offsetA, int offsetB, int offsetC) {
        int before = world.placedBlocks()
            .size();
        boolean applied = NativeStructurePieceAccess.buildPiece(controller, pieceName, offsetA, offsetB, offsetC);
        if (!applied) {
            throw new IllegalStateException(
                "Structure piece \"" + pieceName
                    + "\" could not be applied: "
                    + NativeStructurePieceAccess.unavailableReason());
        }
        int removed = before - world.placedBlocks()
            .size();
        if (removed > 0) hiddenBlocks += removed;
        return removed;
    }

    /**
     * Applies a running state to a native TileEntity through the TileEntity's own NBT contract.
     *
     * <p>
     * The round trip is the point, and it is the same one {@link PreviewActivationHarness#freeze} performs: the
     * overrides are merged into the NBT the TileEntity just wrote for itself, handed back to its own
     * {@code readFromNBT}, and read out again. A field the TileEntity ignores, clamps or derives therefore shows
     * up here rather than at draw time, and no private field is ever written.
     * </p>
     *
     * @param refreezeEachFrame whether this carrier advances its own animation while being drawn, and so has to
     *                          be restored before every frame
     */
    void applyState(TileEntity tileEntity, NBTTagCompound overrides, boolean refreezeEachFrame) {
        if (tileEntity == null) throw new IllegalArgumentException("A TileEntity is required to apply effect state");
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
                "Effect carrier " + tileEntity.getClass()
                    .getName() + " is not registered with GameRegistry, so its state cannot be restored");
        }
        BlockPosition position = new BlockPosition(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord);
        carriers.put(
            position,
            tileEntity.getClass()
                .getName());
        if (!refreezeEachFrame) return;
        if (refreezePositions.size() >= MAX_REFREEZE_POSITIONS && !refreezePositions.contains(position)) {
            throw new IllegalStateException(
                "An effect asked for more than " + MAX_REFREEZE_POSITIONS
                    + " per-frame refreeze positions; only effect carriers may be refrozen, never the structure");
        }
        refreezePositions.add(position);
    }

    /**
     * Declares the finite world-space box the camera has to contain for this effect to be visible.
     *
     * <p>
     * Needed because the native boxes are unusable as framing hints: {@code TileEntitySpaceElevatorCable}
     * returns {@code INFINITE_EXTENT_AABB}, and {@code TileEntityForgeOfGods} reports its position expanded by
     * 122 blocks on every axis. Both are correct culling boxes and both would either be rejected outright or
     * shrink the machine to a few pixels.
     * </p>
     */
    void declareRenderBounds(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        renderBounds = new double[] { Math.min(minX, maxX), Math.min(minY, maxY), Math.min(minZ, maxZ),
            Math.max(minX, maxX), Math.max(minY, maxY), Math.max(minZ, maxZ) };
    }

    /** World-space {@code {minX, minY, minZ, maxX, maxY, maxZ}}, or {@code null} when the effect declared none. */
    double[] declaredRenderBounds() {
        return renderBounds == null ? null : renderBounds.clone();
    }

    Set<BlockPosition> refreezePositions() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(refreezePositions));
    }

    Map<BlockPosition, String> carriers() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(carriers));
    }

    int hiddenBlocks() {
        return hiddenBlocks;
    }
}
