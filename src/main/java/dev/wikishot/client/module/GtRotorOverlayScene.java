package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * A {@link BlockScene} that adds exactly one thing to the scene it wraps: the machine's own nine-cell rotor overlay,
 * driven into one requested state on each block that draws it.
 *
 * <p>
 * Which block that is comes from the capability, and it is not always the controller: a machine that takes a rotor
 * hatch has no rotor drawing of its own, and the hatch draws around its own position instead. A structure may hold
 * more than one, so this drives every match rather than the first.
 * </p>
 *
 * <p>
 * A decorator rather than a new branch inside {@link SyntheticBlockScene}, for the same reason
 * {@link BeaconBeamScene} is one: the existing scene keeps doing what it does, and this capability is one file that
 * can be read — or removed — on its own. The wrapping happens when a session is opened on a machine registry entry,
 * so a plain region capture has no instance of this class at all and cannot be affected by it.
 * </p>
 *
 * <p>
 * Unlike the beam layer this one is <em>not</em> part of the cached scene: a fresh instance is made for every
 * session, and that is a requirement rather than a detail. The table it registers into is global and keyed by world
 * instance, so this object has to remember which world it wrote to — and a preview and a queue export of the same
 * machine run at the same time on two different worlds. A shared copy would let the second session take the first
 * session's registration for its own and skip its own, then unregister the first session's world on close: a preview
 * with blades and an export without them. The rule is that session state lives in an object that lives one session.
 * </p>
 *
 * <p>
 * Every method is forwarded, including the interface's own defaults. That is not boilerplate: a decorator that
 * silently stopped forwarding {@link #frozenTotalWorldTime()} would drop another decorator's frozen clock the
 * moment both were applied, which is exactly the kind of fault that shows up as a picture that is subtly wrong.
 * </p>
 *
 * <p>
 * The overlay is registered once for the life of a session, not once per frame. GregTech's registration first
 * removes the machine's previous nine cells and then adds nine fresh ones, and the removal path cannot clear its
 * own per-chunk index — so a per-frame re-registration would add nine dead entries to a table that only grows,
 * roughly five hundred a second. GregTech itself registers on the first tick and on an explicit texture update, and
 * this matches that: a frozen snapshot has nothing that could reset the state between frames.
 * </p>
 */
final class GtRotorOverlayScene implements BlockScene {

    private final BlockScene delegate;
    private final GtRotorOverlayCapability capability;
    private final GtRotorState state;
    /** The world whose overlay table this session wrote into, taken from its tiles; the cleanup names it exactly. */
    private World registeredWorld;
    /** One attempt per session, so a machine that could not be driven does not rescan its tiles every frame. */
    private boolean attempted;
    private GtRotorOverlayAdapter.Outcome outcome;
    private int applyFailures;
    private String applyFailure = "";
    private int cleanupFailures;
    private String cleanupFailure = "";

    GtRotorOverlayScene(BlockScene delegate, GtRotorOverlayCapability capability, GtRotorState state) {
        this.delegate = delegate;
        this.capability = capability;
        this.state = state == null ? GtRotorState.DEFAULT : state;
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

    @Override
    public long frozenTotalWorldTime() {
        return delegate.frozenTotalWorldTime();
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
        if (capability == null) return lines;
        StringBuilder line = new StringBuilder("Rotor overlay: state=").append(state)
            .append(", capability=")
            .append(capability.name())
            .append(", requested=")
            .append(attempted ? "yes" : "not yet");
        if (outcome != null) {
            // targets against registeredTargets is the whole point of this line: a machine whose blocks were found
            // but did not all take is drawing a partial rotor, and nothing else in the picture would say so. The
            // count is per block and asks only about each block's own centre cell, so it is not a nine-cell tally.
            line.append(", machines=")
                .append(outcome.machines)
                .append(", targets=")
                .append(outcome.targets)
                .append(", registeredTargets=")
                .append(outcome.registeredTargets);
            if (!outcome.note.isEmpty()) line.append(", note=")
                .append(outcome.note);
        }
        if (applyFailures > 0) {
            line.append(", applyFailures=")
                .append(applyFailures);
            if (!applyFailure.isEmpty()) line.append(", applyNote=")
                .append(applyFailure);
        }
        if (cleanupFailures > 0) {
            line.append(", cleanupFailures=")
                .append(cleanupFailures);
            if (!cleanupFailure.isEmpty()) line.append(", cleanupNote=")
                .append(cleanupFailure);
        }
        lines.add(line.toString());
        return lines;
    }

    @Override
    public void prepareFrame(List<TileEntity> contentTileEntities) {
        delegate.prepareFrame(contentTileEntities);
        if (capability == null || attempted) return;
        attempted = true;
        // Taken from the session's own tiles before anything is written, not reported back afterwards. The table is
        // keyed by world, so the world is the thing that has to stay droppable, and deriving it here means no failure
        // path can leave the table written and unattributed.
        registeredWorld = worldOf(contentTileEntities);
        try {
            outcome = GtRotorOverlayAdapter.apply(capability, state, contentTileEntities);
        } catch (RuntimeException | LinkageError failure) {
            // A rotor overlay that cannot be driven costs the overlay, never the picture. Recorded so the failure is
            // visible in the drawer instead of being a picture with no blades that nobody can explain.
            outcome = null;
            applyFailures++;
            applyFailure = describe(failure);
        }
    }

    @Override
    public void closeScene() {
        delegate.closeScene();
        if (registeredWorld != null) {
            try {
                GtRotorOverlayAdapter.unregister(registeredWorld);
            } catch (RuntimeException | LinkageError failure) {
                cleanupFailures++;
                cleanupFailure = "unregister: " + describe(failure);
            }
        }
        // Defence in depth, not the mechanism: a fresh wrapper is made for every session, so the next session cannot
        // inherit this one's world. It costs nothing and leaves the object reusable.
        registeredWorld = null;
        attempted = false;
    }

    /** The world this session's tiles live in — the table's key — or {@code null} when there are no tiles. */
    private static World worldOf(List<TileEntity> contentTileEntities) {
        if (contentTileEntities == null) return null;
        for (TileEntity tile : contentTileEntities) {
            if (tile != null && tile.getWorldObj() != null) return tile.getWorldObj();
        }
        return null;
    }

    private static String describe(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass()
            .getSimpleName() + (message == null || message.isEmpty() ? "" : ": " + message);
    }
}
