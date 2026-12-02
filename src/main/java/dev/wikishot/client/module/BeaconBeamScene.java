package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * A {@link BlockScene} that adds exactly two things to the scene it wraps: a fixed total world time, and a
 * before-every-frame re-freeze of the structure's beacons.
 *
 * <p>
 * A decorator rather than a new branch inside {@link SyntheticBlockScene}, so the existing scene keeps doing what
 * it does and the beam capability is one file that can be read — or removed — on its own. Everything that is not
 * about beams is delegated unchanged.
 * </p>
 *
 * <p>
 * Two reasons this cannot be done at build time alone. The session rebuilds each TileEntity from its frozen NBT,
 * and {@code isComplete} is runtime-only, so it does not survive the trip; and the vanilla renderer advances the
 * beam scale every time it draws one. Re-applying here, before each frame, is what makes the second export match
 * the first.
 * </p>
 *
 * <p>
 * The framing box is deliberately untouched. A full-scale beam reaches {@value BeaconBeamPlan#BEAM_REACH} blocks
 * above the beacon, and folding that into the bounds would shrink the machine to a speck; the beam is allowed to
 * run out of the top of the picture instead.
 * </p>
 */
final class BeaconBeamScene implements BlockScene {

    private final BlockScene delegate;
    private final BeaconBeamPlan plan;
    private final BeaconBeamState state;
    private int framesPrepared;
    private int beaconsFrozen;

    BeaconBeamScene(BlockScene delegate, BeaconBeamPlan plan, BeaconBeamState state) {
        this.delegate = delegate;
        this.plan = plan == null ? BeaconBeamPlan.empty() : plan;
        this.state = state == null ? BeaconBeamState.DEFAULT : state;
    }

    @Override
    public String sceneId() {
        return delegate.sceneId();
    }

    @Override
    public int dimensionId() {
        return delegate.dimensionId();
    }

    @Override
    public int contentMinimumX() {
        return delegate.contentMinimumX();
    }

    @Override
    public int contentMinimumY() {
        return delegate.contentMinimumY();
    }

    @Override
    public int contentMinimumZ() {
        return delegate.contentMinimumZ();
    }

    @Override
    public int contentMaximumX() {
        return delegate.contentMaximumX();
    }

    @Override
    public int contentMaximumY() {
        return delegate.contentMaximumY();
    }

    @Override
    public int contentMaximumZ() {
        return delegate.contentMaximumZ();
    }

    @Override
    public Block block(int x, int y, int z) {
        return delegate.block(x, y, z);
    }

    @Override
    public List<BlockPosition> previewPositions() {
        return delegate.previewPositions();
    }

    @Override
    public int metadata(int x, int y, int z) {
        return delegate.metadata(x, y, z);
    }

    @Override
    public int lightSample(int x, int y, int z) {
        return delegate.lightSample(x, y, z);
    }

    @Override
    public int power(int x, int y, int z, int direction) {
        return delegate.power(x, y, z, direction);
    }

    @Override
    public BiomeGenBase biome(int x, int z) {
        return delegate.biome(x, z);
    }

    @Override
    public int worldHeight() {
        return delegate.worldHeight();
    }

    @Override
    public int skylightSubtracted() {
        return delegate.skylightSubtracted();
    }

    @Override
    public long worldTime() {
        return delegate.worldTime();
    }

    /**
     * The fixed total time {@code TileEntityBeaconRenderer} scrolls the beam with.
     *
     * <p>
     * Only this scene answers, and only when beams are on. Every other scene gets {@code -1} and keeps the world
     * time it inherited, so no picture that exists today changes because of this file.
     * </p>
     */
    @Override
    public long frozenTotalWorldTime() {
        return state == BeaconBeamState.ON ? BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME : -1L;
    }

    @Override
    public boolean containsHalo(int x, int y, int z) {
        return delegate.containsHalo(x, y, z);
    }

    @Override
    public boolean containsContent(int x, int y, int z) {
        return delegate.containsContent(x, y, z);
    }

    @Override
    public List<RegionTileEntitySnapshot> tileEntities() {
        return delegate.tileEntities();
    }

    @Override
    public List<RegionEntitySnapshot> entities() {
        return delegate.entities();
    }

    @Override
    public Bounds3d renderBounds() {
        return delegate.renderBounds();
    }

    @Override
    public List<String> debugLines() {
        List<String> lines = new ArrayList<>(delegate.debugLines());
        if (plan.supported()) {
            lines.add(
                "Beacon beams: state=" + state
                    + ", frozen="
                    + beaconsFrozen
                    + " of "
                    + plan.size()
                    + ", frames="
                    + framesPrepared
                    + (plan.blockedCount() > 0 ? ", covered=" + plan.blockedCount() : ""));
        }
        return lines;
    }

    @Override
    public void prepareFrame(List<TileEntity> contentTileEntities) {
        delegate.prepareFrame(contentTileEntities);
        if (!plan.supported()) return;
        framesPrepared++;
        beaconsFrozen = BeaconBeamAdapter.apply(plan, state, contentTileEntities);
    }

    @Override
    public void closeScene() {
        delegate.closeScene();
    }
}
