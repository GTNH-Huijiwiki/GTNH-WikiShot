package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import dev.wikishot.selection.BlockPosition;

/**
 * The state a snapshot TileEntity cannot get from its own NBT, rebuilt once when a session opens.
 *
 * <h2>Why this stage has to exist at all</h2>
 *
 * <p>
 * A region snapshot is exactly what the game itself would write to disk: {@code TileEntity.writeToNBT} for every
 * tile, replayed through {@code TileEntity.createAndLoadEntity}. That is a faithful copy of everything a tile
 * <em>persists</em>. It is not a copy of everything a tile <em>is</em>, because a mod is free to keep derived
 * state — the relationships a multiblock has with its neighbours — out of NBT entirely and rebuild it after
 * load, on the first tick, from the blocks that are actually there.
 * </p>
 *
 * <p>
 * Ender IO's TelePad does precisely that: {@code writeCustomNBT} stores energy, target and redstone and never
 * stores {@code inNetwork}, {@code isMaster} or {@code master}; {@code readCustomNBT} only sets
 * {@code autoUpdate = true} so that the first {@code doUpdate()} calls {@code updateConnectedState(true)} and
 * re-forms the 3x3. A loader that never ticks therefore holds nine tiles that each believe they are alone, and
 * {@code TelePadRenderer.renderWorldBlock} draws the un-networked branch — nine ordinary blocks — while
 * {@code TelePadSpecialRenderer} draws nothing, because it is gated on
 * {@code isTravelSource() == isMaster() && inNetwork()}.
 * </p>
 *
 * <h2>Why not just tick every TileEntity</h2>
 *
 * <p>
 * Because a tick is not a rebuild. {@code TileTelePad.doUpdate()} also advances {@code updateRotations()},
 * starts and pitches a {@code MachineSound}, drains power, drives a teleport queue and sends
 * {@code PacketUpdateCoords} — a preview would animate, make noise and talk to the server. The same is true of
 * every machine in the pack, which is the reason WikiShot's preview worlds have never ticked anything and why
 * {@link MultiblockFormedStateAdapter} exists for the GT module for the same class of problem.
 * </p>
 *
 * <p>
 * So the mechanism is general — an ordered stage, run once, after every tile is built and installed — and every
 * participant in it is narrow: it matches its own tiles by exact class, calls the single narrowest entry point
 * it has verified to be side-effect free in this world, and reports what it did. A tile whose mod is not
 * installed is never reached, because its participant cannot resolve its class and skips.
 * </p>
 *
 * <h2>Ordering contract</h2>
 *
 * <p>
 * {@link #prepare(Context)} is called once per session, from the session constructor, after <em>all</em> tiles
 * have been instantiated, had their world and coordinates installed, and been placed in the map the snapshot
 * world answers {@code getTileEntity} from. A participant that ran earlier would look at a half-populated world
 * and conclude the structure is incomplete. It is never called from {@code render()}, so nothing here runs per
 * frame.
 * </p>
 */
interface SnapshotStatePreparation {

    /** Stable identity for the log line and the debug drawer. */
    String id();

    /**
     * Rebuilds whatever this participant owns, or reports why it did not.
     *
     * <p>
     * Implementations must not write blocks, move or spawn entities, play sounds, send packets, consume power or
     * advance an animation, and must not read the live world. Throwing is allowed: the caller isolates each
     * participant, so a failure costs that participant's tiles and nothing else in the region.
     * </p>
     */
    Report prepare(Context context);

    /** Everything a participant may read. The world is the snapshot's, never the live one. */
    final class Context {

        /** The isolated snapshot world; the only world a participant may hand to mod code. */
        final World snapshotWorld;
        /** Every tile in the scene, halo included, already installed and answerable through the world. */
        final Map<BlockPosition, TileEntity> tileEntities;
        /**
         * The positions inside the selection body, halo excluded.
         *
         * <p>
         * Participants that rebuild a structure key off this rather than off {@link #tileEntities}, so a
         * selection that clipped a structure keeps its un-formed appearance instead of borrowing the halo ring
         * the user did not select. The halo is still readable — it has to be, or face culling would be wrong —
         * but it does not vote on whether a structure is complete.
         * </p>
         */
        final Set<BlockPosition> selectedContent;
        final String sceneId;

        Context(World snapshotWorld, Map<BlockPosition, TileEntity> tileEntities, Set<BlockPosition> selectedContent,
            String sceneId) {
            this.snapshotWorld = snapshotWorld;
            this.tileEntities = Collections.unmodifiableMap(tileEntities);
            this.selectedContent = Collections.unmodifiableSet(new LinkedHashSet<>(selectedContent));
            this.sceneId = sceneId;
        }

        /** The tile at a position, or null. Reads the same map the snapshot world answers from. */
        TileEntity contentTileEntity(BlockPosition position) {
            return selectedContent.contains(position) ? tileEntities.get(position) : null;
        }
    }

    /**
     * What a participant did, in the shape the log line and the debug drawer both need.
     *
     * <p>
     * {@code candidates} counts the tiles this participant recognised, {@code networks} the structures it
     * decided were complete, {@code masters} and {@code members} what the mod's own code produced afterwards.
     * When {@code masters} is not {@code networks}, or {@code members} is not what the structure size implies,
     * the rebuild did something other than what was intended and the numbers say so rather than hiding it.
     * </p>
     */
    final class Report {

        final String id;
        final int candidates;
        final int networks;
        final int masters;
        final int members;
        final int failures;
        final String detail;

        Report(String id, int candidates, int networks, int masters, int members, int failures, String detail) {
            this.id = id;
            this.candidates = candidates;
            this.networks = networks;
            this.masters = masters;
            this.members = members;
            this.failures = failures;
            this.detail = detail;
        }

        static Report skipped(String id, String reason) {
            return new Report(id, 0, 0, 0, 0, 0, "skipped: " + reason);
        }

        /** True when this participant found nothing of its own and nothing went wrong; not worth a log line. */
        boolean quiet() {
            return candidates == 0 && failures == 0;
        }

        /** The mandated shape, so one grep finds every compatibility stage in a session log. */
        String logLine() {
            return "adapter=" + id
                + ", candidates="
                + candidates
                + ", networks="
                + networks
                + ", masters="
                + masters
                + ", members="
                + members
                + ", failures="
                + failures;
        }

        @Override
        public String toString() {
            return detail.isEmpty() ? logLine() : logLine() + ", " + detail;
        }
    }

    /**
     * The table of participants.
     *
     * <p>
     * One entry today. It is a list rather than an {@code if} in the session so that the scope of every such
     * compatibility is written down in one place, and so that a snapshot containing no mod WikiShot has an
     * adapter for cannot be reached by any of this.
     * </p>
     */
    final class Registry {

        private static final List<SnapshotStatePreparation> PARTICIPANTS = Collections.unmodifiableList(
            java.util.Arrays.<SnapshotStatePreparation>asList(
                new EnderIoTelePadPreparation(),
                new ThaumcraftSnapshotPreparation(),
                new SgCraftSnapshotPreparation()));

        private Registry() {}

        static List<SnapshotStatePreparation> all() {
            return PARTICIPANTS;
        }

        /**
         * Runs every participant once, isolating each.
         *
         * <p>
         * A participant that throws is logged and skipped; the region keeps every other tile, because a picture
         * missing one mod's structural detail is a better outcome than no picture at all. This mirrors the
         * per-TileEntity and per-entity failure policy the render passes already use.
         * </p>
         */
        static List<Report> runAll(Context context) {
            List<Report> reports = new ArrayList<>();
            for (SnapshotStatePreparation participant : all()) {
                Report report;
                try {
                    report = participant.prepare(context);
                } catch (RuntimeException | LinkageError failure) {
                    report = new Report(participant.id(), 0, 0, 0, 0, 1, "threw: " + failure);
                    dev.wikishot.WikiShot.LOG.error(
                        "Snapshot state preparation failed: subject={}, stage=prepare-snapshot-state, adapter={}",
                        context.sceneId,
                        participant.id(),
                        failure);
                }
                if (report != null) reports.add(report);
            }
            return reports;
        }
    }
}
