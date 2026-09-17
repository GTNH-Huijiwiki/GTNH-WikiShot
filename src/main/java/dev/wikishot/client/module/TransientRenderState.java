package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.tileentity.TileEntity;

import dev.wikishot.WikiShot;

/**
 * Render state a TileEntity holds on the client but never writes to NBT, carried across the snapshot boundary.
 *
 * <h2>Why NBT is not enough</h2>
 *
 * <p>
 * A region snapshot is {@code TileEntity.writeToNBT} replayed through {@code TileEntity.createAndLoadEntity}. That
 * is a faithful copy of everything a tile <em>persists</em>, and {@link SnapshotStatePreparation} covers the case
 * where a mod can rebuild the rest from its neighbours after load. Neither reaches a third case: state the client
 * never computes at all, because the server computed it and sent it in a packet.
 * </p>
 *
 * <p>
 * Applied Energistics is the clearest example. {@code PartCable.connections} is a private {@code EnumSet} with no
 * NBT methods of any kind; {@code writeToStream} fills the packet from {@code getGridNode().getConnections()}, and
 * {@code AENetworkProxy.getNode()} only ever creates a node when {@code Platform.isServer()}. A client-side copy
 * therefore has no grid to ask and no code path that would recompute the answer, so asking it to describe itself
 * would only repackage the empty set. BuildCraft and LogisticsPipes reach the same end by a different route: both
 * keep a {@code PipeRenderState} whose connection matrix is filled during {@code updateEntity}, and WikiShot never
 * ticks anything.
 * </p>
 *
 * <h2>Where the state does exist</h2>
 *
 * <p>
 * On the live tile, at the moment the player frames the selection. It received the packet minutes ago and has been
 * rendering from it ever since. So the state is captured there, beside {@code writeToNBT}, while the real tile is
 * still reachable, and replayed onto the copy right after it is created.
 * </p>
 *
 * <h2>What an adapter is allowed to do</h2>
 *
 * <p>
 * Each adapter uses the mod's own serialization, on the mod's own public carrier: BuildCraft and LogisticsPipes
 * both expose {@code public final PipeRenderState renderState} with {@code writeData} / {@code readData}, so the
 * bytes in the snapshot are in the mod's format and stay the mod's business. Nothing here invents a connection
 * rule, because a rule WikiShot invented would be a rule that drifts from the picture the game draws: colour
 * mismatched AE cables that refuse to connect, dense cable channel counts, P2P tunnels.
 * </p>
 *
 * <p>
 * Everything is optional, resolved by name, cached per class, and isolated: an adapter that throws makes one tile
 * lose its connections, never the picture. A pack without the mod resolves nothing and costs nothing.
 * </p>
 */
interface TransientRenderState {

    /** Stable short id, stored in the snapshot beside the bytes and printed in the log. */
    String id();

    /** Cheap enough to ask for every captured tile: an exact class-name match, cached by the adapter. */
    boolean handles(TileEntity live);

    /**
     * The mod's own encoding of this tile's client render state.
     *
     * @return the bytes, or {@code null} when this tile has nothing worth carrying
     */
    byte[] capture(TileEntity live) throws Exception;

    /** Replays the bytes {@link #capture} produced onto a freshly created copy. */
    void restore(TileEntity copy, byte[] state) throws Exception;

    /** What a snapshot carries for one tile: which adapter wrote the bytes, and the bytes. */
    final class Captured {

        final String adapterId;
        final byte[] state;

        Captured(String adapterId, byte[] state) {
            this.adapterId = adapterId;
            this.state = state;
        }
    }

    /**
     * The participants, and the two isolated entry points the snapshot uses.
     *
     * <p>
     * Declaration order is the resolution order. It only matters if two adapters ever claimed the same class, which
     * none of them do: each matches one mod's own tile class by name.
     * </p>
     */
    final class Registry {

        private static final List<TransientRenderState> PARTICIPANTS = Collections.unmodifiableList(
            Arrays.asList(new Ae2CableRenderState(), new BuildCraftPipeRenderState(), new LogisticsPipeRenderState()));

        /** One line per (adapter, phase, failure class), so a broken mod is reported once and not per tile. */
        private static final Map<String, Boolean> REPORTED = new ConcurrentHashMap<>();

        private Registry() {}

        static List<TransientRenderState> all() {
            return PARTICIPANTS;
        }

        /**
         * Asks each adapter, in order, for the live tile's transient render state.
         *
         * @return what to store, or {@code null} when no adapter claims this tile or none had anything
         */
        static Captured capture(TileEntity live) {
            if (live == null) return null;
            for (TransientRenderState adapter : PARTICIPANTS) {
                try {
                    if (!adapter.handles(live)) continue;
                    byte[] state = adapter.capture(live);
                    if (state == null || state.length == 0) return null;
                    return new Captured(adapter.id(), state);
                } catch (Exception | LinkageError failure) {
                    // A capture that throws costs this tile its connections and nothing else: the NBT copy beside it
                    // is already complete, so the tile still draws, just unconnected. That is exactly the state this
                    // class exists to improve on, and never worse than it.
                    report(adapter.id(), "capture", live, failure);
                    return null;
                }
            }
            return null;
        }

        /** Replays a captured payload onto a copy. Silent no-op when the adapter is gone or the id is unknown. */
        static void restore(TileEntity copy, String adapterId, byte[] state) {
            if (copy == null || adapterId == null || state == null || state.length == 0) return;
            for (TransientRenderState adapter : PARTICIPANTS) {
                if (!adapter.id()
                    .equals(adapterId)) {
                    continue;
                }
                try {
                    adapter.restore(copy, state);
                } catch (Exception | LinkageError failure) {
                    report(adapterId, "restore", copy, failure);
                }
                return;
            }
        }

        private static void report(String adapterId, String phase, TileEntity tile, Throwable failure) {
            String key = adapterId + '/'
                + phase
                + '/'
                + failure.getClass()
                    .getName();
            if (REPORTED.putIfAbsent(key, Boolean.TRUE) != null) return;
            try {
                WikiShot.LOG.warn(
                    "Transient render state {} failed: adapter={}, tileClass={}, pos=({},{},{}). Blocks of this kind "
                        + "will draw unconnected; everything else in the snapshot is unaffected.",
                    phase,
                    adapterId,
                    tile == null ? "<null>"
                        : tile.getClass()
                            .getName(),
                    tile == null ? "?" : String.valueOf(tile.xCoord),
                    tile == null ? "?" : String.valueOf(tile.yCoord),
                    tile == null ? "?" : String.valueOf(tile.zCoord),
                    failure);
            } catch (RuntimeException | LinkageError unloggable) {
                // Reporting a failure must not become a second failure.
            }
        }
    }
}
