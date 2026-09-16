package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.WikiShot;
import dev.wikishot.selection.BlockPosition;

/**
 * What a multiblock does to its own blocks once its structure check passes, that {@code construct} alone does not.
 *
 * <p>
 * {@code construct(trigger, false)} builds the structure a player has to assemble. It is not always the same
 * thing as the structure a <em>formed</em> machine has: a few controllers adjust their own blocks in
 * {@code checkMachine}, after the shape, the casings and the hatches have all been accepted. A preview that stops
 * at {@code construct} therefore shows a correct but pre-formation machine, and for most multiblocks that is
 * invisible — the adjustment is metadata nobody can see. For the Extreme Entity Crusher it is not: its nine
 * diamond spikes are placed pointing down and turned upright afterwards.
 * </p>
 *
 * <h2>Why not simply tick the machine</h2>
 *
 * <p>
 * That is what BlockRenderer6343 does, and it is the generic mechanism this module would otherwise reuse:
 * {@code GuiMultiblockHandler.initializeSceneRenderer} calls
 * {@code TrackedDummyWorld.updateEntitiesForNEI()}, which calls {@code updateEntity()} on every TileEntity in its
 * dummy world, so the controller reaches its own {@code checkMachine} and finishes forming itself.
 * </p>
 *
 * <p>
 * WikiShot deliberately never ticks a machine. Its preview world has no energy network, no server, no neighbours
 * and no save file, and the whole isolation design — the write budgets, the suppressed world updates, the
 * no-op scheduled ticks that keep ProjectRed's tiles from reaching a chunk that does not exist — exists because
 * running a GregTech machine in a fake world is how a preview turns into a crash. Ticking would also run hatch
 * checks, recipe logic, energy draw and the ritual lookup this particular machine performs, none of which a
 * picture needs.
 * </p>
 *
 * <p>
 * So the narrow alternative: reach the one thing the tick would have reached, for the one machine where it is
 * visible, and prove afterwards that nothing else moved. An adapter matches a single controller class, touches a
 * bounded set of positions it has verified in advance, and refuses rather than half-applying.
 * </p>
 */
interface MultiblockFormedStateAdapter {

    /** Stable identity for logs. */
    String id();

    /** The controller class this adapter belongs to — the same identity the running-effect registry keys on. */
    String controllerClassName();

    /**
     * Applies the adjustment to the already-built preview world.
     *
     * <p>
     * Implementations must decide first and write second: work out every position they intend to touch, check
     * that each one really holds what they expect, and abandon the whole adjustment if the count is not what the
     * machine's own code would have produced. A partial application is worse than none, because it is invisible.
     * </p>
     */
    Outcome apply(Context context) throws Exception;

    /** Everything an adapter may read, and the only world it may write to. */
    final class Context {

        final MultiblockPreviewWorld world;
        final GtMultiblockEntry entry;
        final Object controller;
        final BlockPosition controllerPosition;
        final PreviewStructureFacing facing;

        Context(MultiblockPreviewWorld world, GtMultiblockEntry entry, Object controller,
            BlockPosition controllerPosition, PreviewStructureFacing facing) {
            this.world = world;
            this.entry = entry;
            this.controller = controller;
            this.controllerPosition = controllerPosition;
            this.facing = facing;
        }
    }

    /**
     * What an adapter did, in enough detail to audit it from a log line.
     *
     * <p>
     * {@code changed} is the number of positions actually rewritten and {@code expected} what the machine's own
     * code would have rewritten; when they disagree the adapter has refused and {@code applied} is false. The
     * before/after listing is capped, because it is a diagnostic for a person and not a transaction log.
     * </p>
     */
    final class Outcome {

        private static final int MAX_LISTED = 12;

        final String id;
        final boolean applied;
        final int changed;
        final int expected;
        final String basis;
        final String detail;
        /** Distinct before/after transitions, for the debug drawer; {@link #detail} carries every position. */
        final String summary;

        private Outcome(String id, boolean applied, int changed, int expected, String basis, String detail,
            String summary) {
            this.id = id;
            this.applied = applied;
            this.changed = changed;
            this.expected = expected;
            this.basis = basis;
            this.detail = detail;
            this.summary = summary;
        }

        static Outcome skipped(String id, String reason) {
            return new Outcome(id, false, 0, 0, "", "skipped: " + reason, "");
        }

        static Outcome refused(String id, int found, int expected, String basis, String reason) {
            String detail = "refused: " + reason + ", found " + found;
            return new Outcome(id, false, 0, expected, basis, detail, detail);
        }

        static Outcome applied(String id, int expected, String basis, Map<BlockPosition, String> before,
            Map<BlockPosition, String> after) {
            StringBuilder listing = new StringBuilder();
            int listed = 0;
            for (Map.Entry<BlockPosition, String> position : before.entrySet()) {
                if (listed == MAX_LISTED) {
                    listing.append(", and ")
                        .append(before.size() - listed)
                        .append(" more");
                    break;
                }
                if (listed > 0) listing.append(", ");
                listing.append(position.getKey())
                    .append(' ')
                    .append(position.getValue())
                    .append(" -> ")
                    .append(after.get(position.getKey()));
                listed++;
            }
            // The per-position listing goes to the log, where there is room for it. The drawer gets the distinct
            // transitions instead, which is what a person reads to see whether the right thing happened.
            Map<String, Integer> transitions = new LinkedHashMap<>();
            for (Map.Entry<BlockPosition, String> position : before.entrySet()) {
                String transition = position.getValue() + " -> " + after.get(position.getKey());
                Integer previous = transitions.get(transition);
                transitions.put(transition, Integer.valueOf(previous == null ? 1 : previous.intValue() + 1));
            }
            StringBuilder summary = new StringBuilder();
            for (Map.Entry<String, Integer> transition : transitions.entrySet()) {
                if (summary.length() > 0) summary.append(", ");
                summary.append(transition.getKey())
                    .append(" x")
                    .append(transition.getValue());
            }
            return new Outcome(id, true, before.size(), expected, basis, listing.toString(), summary.toString());
        }

        boolean interesting() {
            return applied || !detail.startsWith("skipped: ");
        }

        @Override
        public String toString() {
            return id + ": applied="
                + applied
                + ", changed="
                + changed
                + "/"
                + expected
                + ", basis="
                + basis
                + ", "
                + (summary.isEmpty() ? detail : summary);
        }
    }

    /**
     * The table, keyed by controller implementation class.
     *
     * <p>
     * One entry today. It is a table rather than an {@code if} so that the scope of every such compatibility is
     * written down in one place, and so that a machine without an entry cannot be reached by any of this.
     * </p>
     */
    final class Registry {

        private static volatile Map<String, MultiblockFormedStateAdapter> byController;

        private Registry() {}

        static MultiblockFormedStateAdapter find(GtMultiblockEntry entry) {
            if (entry == null || entry.implementationClass == null) return null;
            return all().get(entry.implementationClass);
        }

        /**
         * Runs the adapter for this machine, if it has one.
         *
         * <p>
         * Never throws into the build: a compatibility that cannot be applied leaves the preview exactly as
         * {@code construct} left it, which is the state every previous release shipped. It is reported, not
         * fatal.
         * </p>
         */
        static Outcome apply(MultiblockPreviewWorld world, GtMultiblockEntry entry, Object controller,
            BlockPosition controllerPosition, PreviewStructureFacing facing) {
            MultiblockFormedStateAdapter adapter = find(entry);
            if (adapter == null) return null;
            Outcome outcome;
            try {
                outcome = adapter.apply(new Context(world, entry, controller, controllerPosition, facing));
            } catch (Exception | LinkageError failure) {
                outcome = Outcome.skipped(adapter.id(), "threw: " + String.valueOf(GtMultiblockAccess.unwrap(failure)));
            }
            if (outcome == null) return null;
            if (outcome.applied) {
                WikiShot.LOG.info(
                    "GT multiblock formed-state adapter applied: module={}, subject={}, adapter={}, changed={}, "
                        + "expected={}, basis={}, detail={}",
                    GtMultiblockModule.ID,
                    entry.subjectId,
                    outcome.id,
                    Integer.valueOf(outcome.changed),
                    Integer.valueOf(outcome.expected),
                    outcome.basis,
                    outcome.detail);
            } else if (outcome.interesting()) {
                WikiShot.LOG.warn(
                    "GT multiblock formed-state adapter refused, the preview keeps what construct built: "
                        + "module={}, subject={}, adapter={}, expected={}, basis={}, detail={}",
                    GtMultiblockModule.ID,
                    entry.subjectId,
                    outcome.id,
                    Integer.valueOf(outcome.expected),
                    outcome.basis,
                    outcome.detail);
            }
            return outcome;
        }

        private static Map<String, MultiblockFormedStateAdapter> all() {
            Map<String, MultiblockFormedStateAdapter> current = byController;
            if (current != null) return current;
            synchronized (Registry.class) {
                if (byController == null) {
                    Map<String, MultiblockFormedStateAdapter> indexed = new LinkedHashMap<>();
                    MultiblockFormedStateAdapter spikes = new EntityCrusherSpikeAdapter();
                    indexed.put(spikes.controllerClassName(), spikes);
                    byController = Collections.unmodifiableMap(indexed);
                }
                return byController;
            }
        }
    }

    /** Shared helper: a readable {@code block@meta} for the diagnostic listing. */
    final class Describe {

        private Describe() {}

        static String blockAt(MultiblockPreviewWorld world, BlockPosition position) {
            net.minecraft.block.Block block = world.getBlock(position.x, position.y, position.z);
            String name = block == null ? "air" : net.minecraft.block.Block.blockRegistry.getNameForObject(block);
            if (name == null) {
                name = block.getClass()
                    .getName();
            }
            return name + "@" + world.getBlockMetadata(position.x, position.y, position.z);
        }

        static ForgeDirection orDefault(ForgeDirection direction) {
            return direction == null || direction == ForgeDirection.UNKNOWN ? ForgeDirection.UP : direction;
        }

        static String positions(List<BlockPosition> positions) {
            return positions.toString();
        }
    }
}
