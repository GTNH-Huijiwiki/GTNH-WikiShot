package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.selection.BlockPosition;

/**
 * Builds one GregTech multiblock inside an isolated world and freezes the result into a {@link BlockScene}.
 *
 * <p>
 * The protocol below is the one GregTech and StructureLib actually expect, but nothing here calls into
 * BlockRenderer6343: WikiShot owns its world, its actor, its item source and its budgets, and reaches GregTech
 * only through the public interfaces resolved by {@link GtMultiblockAccess}.
 * </p>
 *
 * <p>
 * <b>The two StructureLib construction entry points are alternatives, not phases.</b> When BlockRenderer6343's
 * complete creative item resolver is present, an {@code ISurvivalConstructable} is built exactly as NEI builds
 * it: from an empty world through {@code survivalConstruct}. This matters for machines that deliberately put
 * different pieces in {@code construct} and {@code survivalConstruct}, or derive their tiers from different
 * state. Running one after the other can overlay two variants and produce a structure neither entry point asked
 * for.
 * </p>
 *
 * <p>
 * BlockRenderer6343 supplies the missing item-index half of that protocol: its creative source resolves
 * predicate-only elements from NEI's item list. The dependency remains optional. Without it, WikiShot retains
 * the older construct-first compatibility path and its deliberately conservative concrete-stack-only source.
 * </p>
 *
 * <p>
 * On that compatibility route only, the old candidate fill remains available for ambiguous hatches and buses.
 * It is never run after an NEI-compatible survival build, and a failed NEI build falls back to a clean construct
 * world without an overlay.
 * </p>
 *
 * <p>
 * Every stage is named, and a failure reports the stage it failed in. That is the difference between "the Fusion
 * Reactor preview failed" and "the Fusion Reactor failed at place-controller because the machine item refused the
 * position", and it is the only way a user can report something actionable.
 * </p>
 */
final class MultiblockConstructionDriver {

    static final String STAGE_RESOLVE_CONTROLLER = "resolve-controller";
    static final String STAGE_PLACE_CONTROLLER = "place-controller";
    static final String STAGE_SET_FACING = "set-facing";
    static final String STAGE_APPLY_PARAMETERS = "apply-parameters";
    static final String STAGE_PREVIEW_HOOK_BEFORE = "preview-hook-before";
    static final String STAGE_CONSTRUCT = "construct";
    static final String STAGE_FILL_CANDIDATES = "fill-candidates";
    static final String STAGE_OBSERVE_CHANNELS = "observe-channels";
    static final String STAGE_PREVIEW_HOOK_AFTER = "preview-hook-after";
    static final String STAGE_INSTALL_EFFECT = "install-effect";
    static final String STAGE_FREEZE = "freeze";
    static final String STAGE_BOUNDS = "bounds";
    static final String STAGE_PREPARE_SESSION = "prepare-session";

    /** Enough for the largest GTNH structures; small enough that a runaway build fails instead of filling the heap. */
    static final int MAX_BLOCK_WRITES = 200_000;
    static final int MAX_TILE_ENTITIES = 4_096;
    /** A probe only needs the controller's own TileEntity; everything past that is measurement it does not use. */
    static final int PROBE_TILE_ENTITIES = 8;
    /** StructureLib's survival build is incremental, so it has to be driven until it stops changing anything. */
    static final int MAX_SURVIVAL_ITERATIONS = 256;
    /**
     * Wall-clock ceiling for the survival <em>loop</em>, checked between iterations.
     *
     * <p>
     * It bounds how long WikiShot keeps asking for more, and nothing else. A single {@code construct} or
     * {@code survivalConstruct} call is third-party code running on this thread: it cannot be preempted,
     * interrupted or timed out, so this is not a hard timeout on the construct path and there is no such thing.
     * The only defence against a machine that hangs inside one call is the block-write budget, which aborts a
     * runaway build from inside {@code setBlock}.
     * </p>
     */
    static final long MAX_SURVIVAL_LOOP_MILLIS = 15_000L;
    /** A TESR box wider than the structure plus this margin is a culling hint, not a framing hint. */
    static final int MAX_TESR_BOUNDS_MARGIN = 48;
    /**
     * Highest render type vanilla uses; anything above it was handed out by FML to a third-party model.
     *
     * <p>
     * Diagnostic only. It decides what a debug line mentions, never what is built or drawn.
     * </p>
     */
    static final int LAST_VANILLA_RENDER_TYPE = 40;
    /** Distinct entries the custom-model debug line lists before it summarises the rest. */
    static final int MAX_CUSTOM_MODELS_REPORTED = 8;

    private static final int ORIGIN_X = 0;
    private static final int ORIGIN_Y = 64;
    private static final int ORIGIN_Z = 0;
    private static final ForgeDirection FRONT_FACING = ForgeDirection.SOUTH;
    private static final int PLACEMENT_SIDE = 1;

    private MultiblockConstructionDriver() {}

    /** What one completed build produced, including how it was produced. */
    static final class Result {

        final BlockScene scene;
        final String constructPath;
        /** Empty on the preferred path; why the driver had to use its compatibility fallback. */
        final String fallbackReason;
        final int structureBlocks;
        final int tileEntities;
        final int frozenTileEntities;
        final int survivalIterations;
        /** Positions the candidate fill pass resolved after construct left them unsatisfied. */
        final int filledCandidates;
        /** Id of the running effect installed into this scene, or {@code ""} when the machine was built stopped. */
        final String runningEffect;
        /** Effect carriers restored before every frame; the structure around them never is. */
        final int refrozenCarriers;
        /** Structure blocks the running state replaced with air, through the machine's own structure pieces. */
        final int hiddenBlocks;
        /** Recognised heating coils in the frozen structure, whether or not they were switched. */
        final int coilSlots;
        /** Coils actually carrying the working metadata in this scene. */
        final int coilLit;
        final long buildMillis;

        private Result(BlockScene scene, String constructPath, String fallbackReason, int structureBlocks,
            int tileEntities, int frozenTileEntities, int survivalIterations, int filledCandidates,
            String runningEffect, int refrozenCarriers, int hiddenBlocks, int coilSlots, int coilLit,
            long buildMillis) {
            this.scene = scene;
            this.constructPath = constructPath;
            this.fallbackReason = fallbackReason;
            this.structureBlocks = structureBlocks;
            this.tileEntities = tileEntities;
            this.frozenTileEntities = frozenTileEntities;
            this.survivalIterations = survivalIterations;
            this.filledCandidates = filledCandidates;
            this.runningEffect = runningEffect;
            this.refrozenCarriers = refrozenCarriers;
            this.hiddenBlocks = hiddenBlocks;
            this.coilSlots = coilSlots;
            this.coilLit = coilLit;
            this.buildMillis = buildMillis;
        }
    }

    /** Raised with the stage that failed, so the GUI and the log can name it. */
    static final class StageFailure extends RuntimeException {

        private static final long serialVersionUID = 1L;
        final String stage;

        StageFailure(String stage, String message, Throwable cause) {
            super(message, cause);
            this.stage = stage;
        }
    }

    /**
     * Builds the subject and returns a renderable scene.
     *
     * @param source           the live client world, read only for its {@code WorldInfo}
     * @param entry            the catalog entry naming the controller
     * @param triggerStackSize the structure-variant parameter, carried on the trigger stack exactly as GregTech's
     *                         own {@code construct} implementations read it
     */
    static Result build(World source, GtMultiblockEntry entry, MultiblockStructureParameters parameters) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) {
            throw new StageFailure(STAGE_RESOLVE_CONTROLLER, GtMultiblockAccess.unavailableReason(), null);
        }
        long started = System.nanoTime();
        boolean previousMachineUpdate = true;
        boolean machineUpdateChanged = false;
        try {
            try {
                previousMachineUpdate = access.machineUpdateEnabled();
                access.setMachineUpdateEnabled(false);
                machineUpdateChanged = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Only an optimisation on GregTech's side; a build works without it, just noisier.
                GtMultiblockAccess.logOnce(
                    "machine-update-toggle",
                    "GregTech machine-update toggle unavailable; structure builds will run with it enabled");
            }

            // Match BlockRenderer6343/NEI when its complete item resolver is available: an
            // ISurvivalConstructable has two alternative public entry points, not two composable build phases.
            // Starting with construct and then walking survivalConstruct can overlay two different variants when
            // the machine derives their tiers from different state (controller NBT versus trigger stack size).
            boolean neiProtocol = usesNeiSurvivalProtocol(access, entry);
            String neiFallbackReason = "";
            if (neiProtocol) {
                Attempt nei = attempt(source, entry, parameters, access, true, false);
                if (nei.placedStructure()) {
                    return finish(entry, nei, "survival-nei", "", parameters, access, started);
                }
                neiFallbackReason = nei.failure == null
                    ? "NEI-compatible survivalConstruct placed no blocks beyond the controller"
                    : "NEI-compatible survivalConstruct failed: " + describe(nei.failure);
                WikiShot.LOG.info(
                    "NEI-compatible structure build produced nothing, trying construct without a fill overlay: "
                        + "module={}, subject={}, reason={}",
                    GtMultiblockModule.ID,
                    entry.subjectId,
                    neiFallbackReason);
            }

            // Without BR's complete predicate resolver, retain the established construct-first compatibility
            // route. If the NEI route itself failed, construct is a clean fallback: never overlay the failed
            // survival protocol onto it and recreate the mixed-variant state this branch exists to prevent.
            Attempt authoritative = attempt(source, entry, parameters, access, false, !neiProtocol);
            if (authoritative.constructProducedStructure()) {
                return finish(entry, authoritative, "construct", neiFallbackReason, parameters, access, started);
            }

            String fallbackReason = authoritative.failure == null
                ? "construct(trigger, false) placed no blocks beyond the controller"
                : "construct(trigger, false) failed: " + describe(authoritative.failure);
            if (authoritative.placedStructure()) {
                // The candidate fill pass built it instead. That is a usable structure, but every block in it
                // came from the survival machinery, so it is reported as such rather than as a construct result.
                return finish(
                    entry,
                    authoritative,
                    "survival",
                    fallbackReason + "; the candidate fill pass built the structure instead",
                    parameters,
                    access,
                    started);
            }
            if (neiProtocol) {
                throw new StageFailure(
                    STAGE_CONSTRUCT,
                    neiFallbackReason + "; clean construct fallback also placed nothing (" + fallbackReason + ")",
                    authoritative.failure);
            }
            if (!access.isSurvivalConstructable(entry.prototype(access))) {
                throw new StageFailure(STAGE_CONSTRUCT, fallbackReason, authoritative.failure);
            }
            WikiShot.LOG.info(
                "Structure construct path produced nothing, trying the survival fallback: module={}, subject={}, "
                    + "reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                fallbackReason);
            Attempt fallback = attempt(source, entry, parameters, access, true, false);
            if (fallback.placedStructure()) {
                return finish(entry, fallback, "survival", fallbackReason, parameters, access, started);
            }
            throw new StageFailure(
                STAGE_CONSTRUCT,
                fallbackReason + "; the survival fallback also placed nothing"
                    + (fallback.failure == null ? "" : " (" + describe(fallback.failure) + ")"),
                authoritative.failure != null ? authoritative.failure : fallback.failure);
        } finally {
            if (machineUpdateChanged) {
                try {
                    access.setMachineUpdateEnabled(previousMachineUpdate);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError restoreFailure) {
                    WikiShot.LOG.error(
                        "Could not restore the GregTech machine-update flag after a structure build",
                        GtMultiblockAccess.unwrap(restoreFailure));
                }
            }
        }
    }

    /** One complete build in its own throwaway world. */
    private static final class Attempt {

        private final MultiblockPreviewWorld world;
        private final String path;
        private final int survivalIterations;
        private final int filledCandidates;
        /** Blocks present after construct itself ran, before the candidate fill pass added anything. */
        private final int constructPlacedBlocks;
        /** The live MetaTileEntity this attempt built with; a running effect is installed through it. */
        private final Object controller;
        private final Throwable failure;

        private Attempt(MultiblockPreviewWorld world, String path, int survivalIterations, int filledCandidates,
            int constructPlacedBlocks, Object controller, Throwable failure) {
            this.controller = controller;
            this.world = world;
            this.path = path;
            this.survivalIterations = survivalIterations;
            this.filledCandidates = filledCandidates;
            this.constructPlacedBlocks = constructPlacedBlocks;
            this.failure = failure;
        }

        /**
         * Whether {@code construct} itself produced the structure.
         *
         * <p>
         * Kept separate from {@link #placedStructure()} so the reported path stays honest. The candidate fill
         * pass runs inside the construct attempt, so a machine whose {@code construct} places nothing and whose
         * {@code survivalConstruct} places everything would otherwise be reported as an authoritative construct
         * result when every block in it came from the survival machinery.
         * </p>
         */
        private boolean constructProducedStructure() {
            return world != null && constructPlacedBlocks > 1;
        }

        /**
         * Whether this attempt placed anything at all beyond the controller.
         *
         * <p>
         * This is an emptiness test and nothing more. It deliberately says nothing about whether the structure is
         * <em>complete</em>, because no cheap test can: a survival pass that skipped every predicate-only element
         * still places plenty of blocks. This method is therefore only an emptiness gate; protocol selection and
         * item-source capability decide whether the result is authoritative.
         * </p>
         */
        private boolean placedStructure() {
            return world != null && world.placedBlocks()
                .size() > 1;
        }
    }

    private static Attempt attempt(World source, GtMultiblockEntry entry, MultiblockStructureParameters parameters,
        GtMultiblockAccess.Resolved access, boolean survival, boolean fillCandidates) {
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld world = new MultiblockPreviewWorld(source, journal, MAX_TILE_ENTITIES);
        String path = survival ? "survival" : "construct";
        int iterations = 0;
        int filled = 0;
        int afterConstruct = 0;
        Object controller = null;
        try {
            controller = placeController(world, entry, access);
            ItemStack trigger = applyParameters(access, parameters);
            if (!parameters.hatches) removeHatchRequest(access, trigger);
            else if (survival) applyProtocolDefaults(access, entry, trigger);
            previewHook(access, controller, trigger, true);
            if (survival) {
                iterations = runSurvival(access, controller, trigger, world, journal, !parameters.hatches);
                afterConstruct = world.placedBlocks()
                    .size();
            } else {
                runConstruct(access, controller, trigger);
                afterConstruct = world.placedBlocks()
                    .size();
                if (fillCandidates) {
                    filled = fillRequiredCandidates(access, entry, controller, trigger, world, journal);
                }
            }
            previewHook(access, controller, trigger, false);
            return new Attempt(world, path, iterations, filled, afterConstruct, controller, null);
        } catch (StageFailure failure) {
            // Neither path throws out of here. build() decides what a failed attempt means and reports why, so a
            // construct failure that the fallback later rescues is still visible rather than swallowed.
            WikiShot.LOG.info(
                "Structure build attempt failed: module={}, subject={}, path={}, stage={}, reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                path,
                failure.stage,
                String.valueOf(failure.getMessage()));
            return new Attempt(null, path, iterations, filled, afterConstruct, controller, failure);
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Structure build attempt threw: module={}, subject={}, path={}, reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                path,
                String.valueOf(failure.toString()));
            return new Attempt(null, path, iterations, filled, afterConstruct, controller, failure);
        }
    }

    /**
     * Machines whose survivalConstruct was measured to ignore the trigger's stack size, so only {@code construct} can
     * build their size variants (the TecTech quantum computer's rack slices are one).
     */
    private static final java.util.Set<String> CONSTRUCT_ONLY = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void setConstructOnly(String subjectId, boolean constructOnly) {
        if (constructOnly) CONSTRUCT_ONLY.add(subjectId);
        else CONSTRUCT_ONLY.remove(subjectId);
    }

    private static boolean usesNeiSurvivalProtocol(GtMultiblockAccess.Resolved access, GtMultiblockEntry entry) {
        if (CONSTRUCT_ONLY.contains(entry.subjectId)) return false;
        Object prototype = entry.prototype(access);
        return prototype != null && access.isSurvivalConstructable(prototype) && access.hasNeiCreativeItemSource();
    }

    /** Applies the hidden defaults GTGuiMultiblockHandler writes before exposing the trigger to the machine. */
    private static void applyProtocolDefaults(GtMultiblockAccess.Resolved access, GtMultiblockEntry entry,
        ItemStack trigger) {
        if (!usesNeiSurvivalProtocol(access, entry)) return;
        try {
            access.applyNeiPreviewDefaults(trigger);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_APPLY_PARAMETERS,
                "Could not apply NEI's default structure channels",
                GtMultiblockAccess.unwrap(failure));
        }
    }

    /**
     * Hatch elements refuse to place anything unless the trigger asks for hatches, which leaves the position to the
     * next element in line, normally the casing. A measured channel may have put the request on the trigger, so it is
     * taken off rather than merely not added.
     */
    private static void removeHatchRequest(GtMultiblockAccess.Resolved access, ItemStack trigger) {
        try {
            access.removeHatchChannel(trigger);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_APPLY_PARAMETERS,
                "Could not build the structure without hatches",
                GtMultiblockAccess.unwrap(failure));
        }
    }

    /** Runs the same single construction protocol used for the final preview, for parameter and feature probes. */
    private static void runPreferredProtocol(GtMultiblockAccess.Resolved access, GtMultiblockEntry entry,
        Object controller, ItemStack trigger, MultiblockPreviewWorld world, WorldMutationJournal journal) {
        if (usesNeiSurvivalProtocol(access, entry)) {
            runSurvival(access, controller, trigger, world, journal, false);
        } else {
            runConstruct(access, controller, trigger);
        }
    }

    /**
     * Fills the positions {@code construct} could not decide, using the structure's own candidate list.
     *
     * <p>
     * Some elements — hatches, buses, energy inputs — accept several different blocks, and
     * {@code IStructureElement.placeBlock} has no way to pick one, so {@code construct} leaves the position
     * empty. A preview with holes where every real machine has a hatch is wrong, and a per-machine table of
     * coordinates would be worse.
     * </p>
     *
     * <p>
     * StructureLib already answers this question itself. Its default
     * {@code survivalPlaceBlock(t, world, x, y, z, trigger, env)} asks the element for
     * {@code getBlocksToPlace(...)}, returns {@code SKIP} when {@code check(...)} already passes at that
     * position, and otherwise walks {@code BlocksToPlace.getStacks()} offering each candidate to the item
     * source. WikiShot's source accepts any concrete stack, so the <em>first declared candidate</em> is placed:
     * a stable default chosen by the structure definition rather than by WikiShot.
     * </p>
     *
     * <p>
     * Running it over the finished construct world is therefore a fill pass, not a rebuild. Positions construct
     * already satisfied are skipped by the element's own {@code check}, so a complete structure is untouched —
     * which is what the offline regression asserts. Elements whose candidates are only a {@code Predicate} are
     * still skipped, because guessing a stack for an arbitrary predicate would place the wrong block; those are
     * counted and reported rather than silently filled.
     * </p>
     *
     * @return how many additional blocks the fill pass placed
     */
    private static int fillRequiredCandidates(GtMultiblockAccess.Resolved access, GtMultiblockEntry entry,
        Object controller, ItemStack trigger, MultiblockPreviewWorld world, WorldMutationJournal journal) {
        if (!access.isSurvivalConstructable(controller) || world.previewActor() == null) return 0;
        int before = world.placedBlocks()
            .size();
        java.util.Set<BlockPosition> positionsBefore = new java.util.HashSet<>(
            world.placedBlocks()
                .keySet());
        StructureBuildDiagnostics diagnostics = world.previewActor()
            .diagnostics();
        diagnostics.reset();
        Object environment;
        try {
            environment = access.createSurvivalEnvironment(
                access.createCreativeItemSource(controller, diagnostics),
                world.previewActor());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Structure candidate fill skipped, no survival environment: module={}, subject={}, stage={}, "
                    + "reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                STAGE_FILL_CANDIDATES,
                String.valueOf(GtMultiblockAccess.unwrap(failure)));
            return 0;
        }
        long deadline = System.nanoTime() + MAX_SURVIVAL_LOOP_MILLIS * 1_000_000L;
        journal.consumeChanged();
        int iterations = 0;
        try {
            while (iterations < MAX_SURVIVAL_ITERATIONS) {
                iterations++;
                access.survivalConstruct(controller, trigger, Integer.MAX_VALUE, environment);
                if (!journal.consumeChanged()) break;
                if (System.nanoTime() > deadline) break;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // The construct result stands: this pass only ever adds, so a failure here costs detail, not the
            // structure. Anything it already placed is kept.
            WikiShot.LOG.info(
                "Structure candidate fill stopped early: module={}, subject={}, stage={}, iterations={}, reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                STAGE_FILL_CANDIDATES,
                Integer.valueOf(iterations),
                String.valueOf(GtMultiblockAccess.unwrap(failure)));
        }
        // The walker stops the whole traversal on REJECT, so a fill pass that settles early may have been cut
        // off rather than finished. Whatever the build tried to say about that is reported here, next to the
        // count, because the count alone cannot tell the two apart.
        if (!diagnostics.isEmpty()) {
            WikiShot.LOG.info(
                "Structure build diagnostics: module={}, subject={}, stage={}, {}",
                GtMultiblockModule.ID,
                entry.subjectId,
                STAGE_FILL_CANDIDATES,
                diagnostics.summary());
        }
        // Which blocks the fill pass actually added, as distinct block names. A survival walk places what the
        // structure definition declares, and a definition can declare cells that the real machine only ever has
        // in a particular runtime state -- a tank the player fills by pressing a button, for example. Those
        // belong in a running-state option, not in the default picture, and naming them here is how they are
        // found rather than noticed later in an exported image.
        logAddedBlocks(entry, world, positionsBefore);
        logSceneInventory(entry, world);
        int filled = world.placedBlocks()
            .size() - before;
        if (filled > 0) {
            WikiShot.LOG.info(
                "Structure candidate fill placed {} block(s) construct left undecided: module={}, subject={}, "
                    + "stage={}, iterations={}",
                Integer.valueOf(filled),
                GtMultiblockModule.ID,
                entry.subjectId,
                STAGE_FILL_CANDIDATES,
                Integer.valueOf(iterations));
        }
        return filled;
    }

    /** The distinct blocks a fill pass introduced, with a count each, or nothing when it introduced none. */
    private static void logAddedBlocks(GtMultiblockEntry entry, MultiblockPreviewWorld world,
        java.util.Set<BlockPosition> positionsBefore) {
        try {
            java.util.Map<String, Integer> added = new java.util.TreeMap<>();
            for (java.util.Map.Entry<BlockPosition, Block> placed : world.placedBlocks()
                .entrySet()) {
                if (positionsBefore.contains(placed.getKey())) continue;
                String name = blockName(placed.getValue());
                added.merge(name, Integer.valueOf(1), (first, second) -> Integer.valueOf(first + second));
            }
            if (added.isEmpty()) return;
            WikiShot.LOG.info(
                "Structure candidate fill added: module={}, subject={}, stage={}, blocks={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                STAGE_FILL_CANDIDATES,
                added);
        } catch (RuntimeException | LinkageError unloggable) {
            // A diagnostic must never be the reason a structure fails to build.
        }
    }

    /**
     * Every distinct block in the finished scene, with a count.
     *
     * <p>
     * This is the one line that says what the picture actually contains, in the same vocabulary as the machine a
     * player can walk up to. A structure definition may declare cells the real machine only has in a particular
     * runtime state, and an element whose block has no placeable item form may be missing from the picture
     * although the real machine has it. Neither shows up in a block count or a bounding box; both show up here.
     * </p>
     */
    private static void logSceneInventory(GtMultiblockEntry entry, MultiblockPreviewWorld world) {
        try {
            java.util.Map<String, Integer> inventory = new java.util.TreeMap<>();
            for (Block block : world.placedBlocks()
                .values()) {
                inventory
                    .merge(blockName(block), Integer.valueOf(1), (first, second) -> Integer.valueOf(first + second));
            }
            if (inventory.isEmpty()) return;
            WikiShot.LOG.info(
                "Structure scene inventory: module={}, subject={}, distinctBlocks={}, blocks={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                Integer.valueOf(inventory.size()),
                inventory);
        } catch (RuntimeException | LinkageError unloggable) {
            // A diagnostic must never be the reason a structure fails to build.
        }
    }

    /** Says which hatches the built structure holds, the one thing the two hatch builds are meant to differ in. */
    private static void logHatches(GtMultiblockEntry entry, MultiblockPreviewWorld world,
        MultiblockStructureParameters parameters) {
        Map<String, Integer> kinds = new java.util.TreeMap<>();
        int count = 0;
        for (TileEntity tileEntity : world.placedTileEntities()
            .values()) {
            String kind = GtMultiblockAccess.hatchKind(tileEntity);
            if (kind == null) continue;
            kinds.merge(kind, Integer.valueOf(1), Integer::sum);
            count++;
        }
        WikiShot.LOG.info(
            "Structure hatches: module={}, subject={}, requested={}, placed={}, kinds={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            Boolean.valueOf(parameters != null && parameters.hatches),
            Integer.valueOf(count),
            kinds);
    }

    private static String blockName(Block block) {
        if (block == null) return "<null>";
        try {
            return String.valueOf(Block.blockRegistry.getNameForObject(block));
        } catch (RuntimeException | LinkageError unnamed) {
            return block.getClass()
                .getName();
        }
    }

    private static String describe(Throwable failure) {
        if (failure == null) return "";
        String message = failure.getMessage();
        String stage = failure instanceof StageFailure ? "stage=" + ((StageFailure) failure).stage + ", " : "";
        return stage + (message == null || message.isEmpty() ? failure.getClass()
            .getSimpleName() : message);
    }

    /**
     * Places the controller the way a player would, then falls back to GregTech's own MetaTileEntity factory.
     *
     * <p>
     * The item path is preferred because it is the one the machine is written for: {@code ItemMachines} sets the
     * MetaTileEntity, the owner and the initial facing itself. The fallback exists because that path depends on
     * item-use preconditions — replaceable target, edit permission, entity-collision check — that a synthetic
     * world can only approximate, and a preview that cannot be built is worse than one built the short way.
     * </p>
     *
     * @return the controller's MetaTileEntity
     */
    private static Object placeController(MultiblockPreviewWorld world, GtMultiblockEntry entry,
        GtMultiblockAccess.Resolved access) {
        Object prototype = entry.prototype(access);
        if (prototype == null) {
            throw new StageFailure(
                STAGE_RESOLVE_CONTROLLER,
                "GregTech registry slot " + entry.registryIndex + " no longer holds " + entry.subjectId,
                null);
        }
        ItemStack controllerStack;
        try {
            controllerStack = access.stackForm(prototype, 1L);
        } catch (ReflectiveOperationException failure) {
            throw new StageFailure(STAGE_RESOLVE_CONTROLLER, "getStackForm failed", GtMultiblockAccess.unwrap(failure));
        }
        if (controllerStack == null || controllerStack.getItem() == null) {
            throw new StageFailure(STAGE_RESOLVE_CONTROLLER, "Controller has no item form", null);
        }

        MultiblockPreviewPlayer player = createActor(world, entry);
        if (player != null) {
            try {
                controllerStack.copy()
                    .getItem()
                    .onItemUse(
                        controllerStack.copy(),
                        player,
                        world,
                        ORIGIN_X,
                        ORIGIN_Y,
                        ORIGIN_Z,
                        PLACEMENT_SIDE,
                        0.5F,
                        0.5F,
                        0.5F);
            } catch (RuntimeException | LinkageError failure) {
                WikiShot.LOG.info(
                    "Controller item placement threw, falling back to the MetaTileEntity factory: subject={}, "
                        + "reason={}",
                    entry.subjectId,
                    String.valueOf(failure.getMessage()));
            }
        }

        Object gregTechTileEntity = world.getTileEntity(ORIGIN_X, ORIGIN_Y, ORIGIN_Z);
        if (!access.isGregTechTileEntity(gregTechTileEntity)) {
            gregTechTileEntity = placeControllerDirectly(world, entry, access, prototype);
        }
        Object metaTileEntity;
        try {
            metaTileEntity = access.metaTileEntityOf(gregTechTileEntity);
            if (metaTileEntity == null) {
                metaTileEntity = access.newMetaEntity(prototype, gregTechTileEntity);
                access.setMetaTileEntity(gregTechTileEntity, metaTileEntity);
                metaTileEntity = access.metaTileEntityOf(gregTechTileEntity);
            }
        } catch (ReflectiveOperationException failure) {
            throw new StageFailure(
                STAGE_PLACE_CONTROLLER,
                "Could not attach the MetaTileEntity",
                GtMultiblockAccess.unwrap(failure));
        }
        if (metaTileEntity == null) {
            throw new StageFailure(STAGE_PLACE_CONTROLLER, "Controller placed without a MetaTileEntity", null);
        }
        if (!access.isConstructable(metaTileEntity)) {
            throw new StageFailure(
                STAGE_PLACE_CONTROLLER,
                "Placed controller is not IConstructable: " + metaTileEntity.getClass()
                    .getName(),
                null);
        }

        try {
            access.setFrontFacing(gregTechTileEntity, FRONT_FACING);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_SET_FACING,
                "Could not set the controller facing",
                GtMultiblockAccess.unwrap(failure));
        }
        return metaTileEntity;
    }

    /**
     * Creates the actor both placement paths need, or {@code null} when the environment cannot provide one.
     *
     * <p>
     * {@code EntityPlayer}'s constructor builds an inventory container, which drags in the recipe registry. That
     * is always available in a running client and can be absent in stripped environments, and a third-party
     * {@code EntityPlayer} patch is allowed to throw. Losing the actor costs the item-use placement path and the
     * survival build path, both of which have working fallbacks, so it is reported rather than fatal.
     * </p>
     */
    private static MultiblockPreviewPlayer createActor(MultiblockPreviewWorld world, GtMultiblockEntry entry) {
        try {
            MultiblockPreviewPlayer player = new MultiblockPreviewPlayer(world);
            world.setPreviewActor(player);
            return player;
        } catch (RuntimeException | LinkageError failure) {
            GtMultiblockAccess.logOnce(
                "preview-actor",
                "No build actor could be created; structure builds will use direct placement and the construct "
                    + "path only: subject={}, reason={}",
                entry.subjectId,
                String.valueOf(failure.toString()));
            return null;
        }
    }

    private static Object placeControllerDirectly(MultiblockPreviewWorld world, GtMultiblockEntry entry,
        GtMultiblockAccess.Resolved access, Object prototype) {
        Block machineBlock = access.machineBlock();
        int baseType;
        try {
            baseType = access.tileEntityBaseType(prototype);
        } catch (ReflectiveOperationException failure) {
            throw new StageFailure(
                STAGE_PLACE_CONTROLLER,
                "getTileEntityBaseType failed",
                GtMultiblockAccess.unwrap(failure));
        }
        world.setBlock(ORIGIN_X, ORIGIN_Y, ORIGIN_Z, machineBlock, baseType, 0);
        Object created = world.getTileEntity(ORIGIN_X, ORIGIN_Y, ORIGIN_Z);
        if (!access.isGregTechTileEntity(created)) {
            throw new StageFailure(
                STAGE_PLACE_CONTROLLER,
                "GregTech machine block produced " + (created == null ? "no TileEntity"
                    : created.getClass()
                        .getName()),
                null);
        }
        return created;
    }

    /**
     * Builds the trigger stack that carries the whole parameter snapshot.
     *
     * <p>
     * Two independent inputs ride on one stack. {@code trigger.stackSize} is the structure variant — GregTech's
     * {@code construct} implementations read it directly, which is how the PCB Factory chooses between its three
     * layouts. Named channel tiers go into the stack's NBT through StructureLib's own
     * {@code ChannelDataAccessor.setChannelData}, which is the only supported way to set them, and they are
     * written <em>before</em> {@code onPreviewConstruct} so the machine sees the final configuration from its
     * first hook onwards rather than halfway through.
     * </p>
     *
     * <p>
     * A channel left unset is not the same as a channel set to zero: {@code getChannelData} falls back to the
     * stack size when a channel is absent, so omitting one lets the machine keep its own default instead of
     * receiving a value WikiShot invented.
     * </p>
     */
    private static ItemStack applyParameters(GtMultiblockAccess.Resolved access,
        MultiblockStructureParameters parameters) {
        try {
            ItemStack trigger = access.newTriggerStack(parameters.triggerStackSize);
            for (Map.Entry<String, Integer> channel : parameters.channelTiers()
                .entrySet()) {
                access.setChannelData(
                    trigger,
                    channel.getKey(),
                    channel.getValue()
                        .intValue());
            }
            return trigger;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_APPLY_PARAMETERS,
                "Could not build the structure trigger",
                GtMultiblockAccess.unwrap(failure));
        }
    }

    private static void previewHook(GtMultiblockAccess.Resolved access, Object controller, ItemStack trigger,
        boolean before) {
        if (!access.isPreviewModifier(controller)) return;
        String stage = before ? STAGE_PREVIEW_HOOK_BEFORE : STAGE_PREVIEW_HOOK_AFTER;
        try {
            if (before) access.previewConstruct(controller, trigger);
            else access.previewStructureComplete(controller, trigger);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // A preview hook is an optional courtesy from the machine; losing it costs detail, not the structure.
            WikiShot.LOG.warn(
                "Structure preview hook failed: stage={}, controller={}",
                stage,
                controller.getClass()
                    .getName(),
                GtMultiblockAccess.unwrap(failure));
        }
    }

    /**
     * @param hatchesOnlyWhereRequired build without hatches, giving in one position at a time: some positions take a
     *                                 hatch and nothing else, and StructureLib stops at the first one it cannot fill,
     *                                 leaving everything after it unbuilt
     */
    private static int runSurvival(GtMultiblockAccess.Resolved access, Object controller, ItemStack trigger,
        MultiblockPreviewWorld world, WorldMutationJournal journal, boolean hatchesOnlyWhereRequired) {
        if (world.previewActor() == null) {
            throw new StageFailure(STAGE_CONSTRUCT, "No build actor is available for a survival build", null);
        }
        StructureBuildDiagnostics diagnostics = world.previewActor()
            .diagnostics();
        diagnostics.reset();
        Object environment;
        try {
            environment = access.createSurvivalEnvironment(
                access.createCreativeItemSource(controller, diagnostics),
                world.previewActor());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_CONSTRUCT,
                "Could not create a survival build environment",
                GtMultiblockAccess.unwrap(failure));
        }
        long deadline = System.nanoTime() + MAX_SURVIVAL_LOOP_MILLIS * 1_000_000L;
        journal.consumeChanged();
        int iterations = 0;
        int required = 0;
        while (iterations < MAX_SURVIVAL_ITERATIONS) {
            iterations++;
            try {
                access.survivalConstruct(controller, trigger, Integer.MAX_VALUE, environment);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                throw new StageFailure(STAGE_CONSTRUCT, "survivalConstruct failed", GtMultiblockAccess.unwrap(failure));
            }
            boolean changed = journal.consumeChanged();
            if (!changed && hatchesOnlyWhereRequired
                && placeRequiredHatch(access, controller, trigger, environment, journal)) {
                required++;
                changed = true;
            }
            if (!changed) {
                if (required > 0) {
                    WikiShot.LOG.info(
                        "Structure positions that only take a hatch: module={}, subject=<survival>, filled={}",
                        GtMultiblockModule.ID,
                        Integer.valueOf(required));
                }
                if (!diagnostics.isEmpty()) {
                    WikiShot.LOG.info(
                        "Structure build diagnostics: module={}, subject=<survival>, stage={}, {}",
                        GtMultiblockModule.ID,
                        STAGE_CONSTRUCT,
                        diagnostics.summary());
                }
                return iterations;
            }
            if (System.nanoTime() > deadline) {
                throw new StageFailure(
                    STAGE_CONSTRUCT,
                    "Survival build did not settle within " + MAX_SURVIVAL_LOOP_MILLIS + " ms",
                    null);
            }
        }
        throw new StageFailure(
            STAGE_CONSTRUCT,
            "Survival build did not settle within " + MAX_SURVIVAL_ITERATIONS + " iterations",
            null);
    }

    /**
     * Called when a build without hatches has stopped. Everything before the position it stopped at is in place, so
     * asking for hatches with a budget of one element fills that position and no other.
     *
     * @return whether anything was placed; if not, the structure is as complete as it is going to get
     */
    private static boolean placeRequiredHatch(GtMultiblockAccess.Resolved access, Object controller, ItemStack trigger,
        Object environment, WorldMutationJournal journal) {
        try {
            access.applyNeiPreviewDefaults(trigger);
            try {
                access.survivalConstruct(controller, trigger, 1, environment);
            } finally {
                access.removeHatchChannel(trigger);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_CONSTRUCT,
                "Could not fill a position that only takes a hatch",
                GtMultiblockAccess.unwrap(failure));
        }
        return journal.consumeChanged();
    }

    private static void runConstruct(GtMultiblockAccess.Resolved access, Object controller, ItemStack trigger) {
        try {
            access.construct(controller, trigger, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new StageFailure(
                STAGE_CONSTRUCT,
                "construct(trigger, false) failed",
                GtMultiblockAccess.unwrap(failure));
        }
    }

    /**
     * Turns the winning attempt into a scene, optionally running first.
     *
     * <p>
     * The effect is installed here, on the world the structure was actually built in, and not inside
     * {@link #attempt}. That placement is what makes three separate requirements hold at once: the structure and
     * its effect share one world and one freeze, so they cannot disagree; the effect runs exactly once even when
     * the survival fallback was needed; and an effect failure is an effect failure rather than a build failure
     * that sends the driver off to retry the whole structure by another path.
     * </p>
     */
    private static Result finish(GtMultiblockEntry entry, Attempt attempt, String path, String fallbackReason,
        MultiblockStructureParameters parameters, GtMultiblockAccess.Resolved access, long started) {
        // Before anything is frozen: the few adjustments a machine makes to its own blocks once its structure
        // check passes, which construct alone does not perform. Never fatal — a refused adapter leaves exactly
        // what construct built.
        MultiblockFormedStateAdapter.Outcome formedState = attempt.world == null ? null
            : MultiblockFormedStateAdapter.Registry.apply(
                attempt.world,
                entry,
                attempt.controller,
                new BlockPosition(ORIGIN_X, ORIGIN_Y, ORIGIN_Z),
                PreviewStructureFacing.of(attempt.controller, FRONT_FACING));
        MultiblockEffectInstallation installation = installRunningEffect(entry, attempt, parameters, access);
        if (parameters != null && parameters.controllerActive) activateController(entry, attempt);
        return freeze(entry, attempt, path, fallbackReason, installation, parameters, formedState, started);
    }

    private static void activateController(GtMultiblockEntry entry, Attempt attempt) {
        TileEntity tile = attempt.world == null ? null : attempt.world.getTileEntity(ORIGIN_X, ORIGIN_Y, ORIGIN_Z);
        GtRotorOverlayAccess access = GtRotorOverlayAccess.resolved();
        if (access == null || !access.isMachine(tile)) {
            WikiShot.LOG.warn(
                "Controller could not be shown active: subject={}, tile={}",
                entry.subjectId,
                tile == null ? "none"
                    : tile.getClass()
                        .getName());
            return;
        }
        access.setActive(tile, true);
    }

    /**
     * Applies the machine's verified native running state to the structure that is already standing.
     *
     * <p>
     * Returns {@code null} whenever the preview is of a stopped machine, which is every machine without a
     * registered effect and every machine whose switch is off. A failure is raised as a {@link StageFailure}
     * naming the installation stage, the controller, the effect and the renderer, so the session open fails with
     * something a person can act on rather than silently serving a stopped machine that was asked to run.
     * </p>
     */
    private static MultiblockEffectInstallation installRunningEffect(GtMultiblockEntry entry, Attempt attempt,
        MultiblockStructureParameters parameters, GtMultiblockAccess.Resolved access) {
        if (!parameters.runningEffect) return null;
        MultiblockRunningEffect effect = MultiblockRunningEffectRegistry.find(entry);
        if (effect == null) {
            throw new StageFailure(
                STAGE_INSTALL_EFFECT,
                "No running effect is registered for " + entry.implementationClass,
                null);
        }
        String unavailable = effect.unavailableReason();
        if (unavailable != null) {
            throw new StageFailure(
                STAGE_INSTALL_EFFECT,
                "Running effect " + effect.id() + " is unavailable on this client: " + unavailable,
                null);
        }
        if (attempt.controller == null) {
            throw new StageFailure(
                STAGE_INSTALL_EFFECT,
                "Running effect " + effect.id() + " needs the live controller, and this build has none",
                null);
        }
        MultiblockEffectInstallation installation = new MultiblockEffectInstallation(
            attempt.world,
            access,
            entry,
            parameters,
            attempt.controller,
            new BlockPosition(ORIGIN_X, ORIGIN_Y, ORIGIN_Z),
            FRONT_FACING);
        try {
            effect.install(installation);
        } catch (Exception | LinkageError failure) {
            throw new StageFailure(
                STAGE_INSTALL_EFFECT,
                "Running effect " + effect.id()
                    + " failed at stage "
                    + installation.stage()
                    + ": controller="
                    + entry.implementationClass
                    + ", renderer="
                    + effect.rendererClassName()
                    + ", carriers="
                    + installation.carriers()
                        .size()
                    + ", reason="
                    + GtMultiblockAccess.unwrap(failure),
                GtMultiblockAccess.unwrap(failure));
        }
        WikiShot.LOG.info(
            "GT multiblock running effect installed: module={}, subject={}, effect={}, renderer={}, carriers={}, "
                + "hiddenBlocks={}, refrozenPerFrame={}, compatibilityAdapter={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            effect.id(),
            effect.rendererClassName(),
            Integer.valueOf(
                installation.carriers()
                    .size()),
            Integer.valueOf(installation.hiddenBlocks()),
            Integer.valueOf(
                installation.refreezePositions()
                    .size()),
            Boolean.valueOf(installation.usedCompatibilityAdapter()));
        return installation;
    }

    /**
     * Copies the finished world into an immutable scene and works out how to frame it.
     *
     * <p>
     * The coil running state is applied here, between the last block write and the freeze, which is the only
     * moment it can be: the metadata GregTech itself gives a running coil ({@code base + 16}) does not fit in a
     * 1.7.10 chunk, so it is written into the frozen copy rather than into the preview world. After this point the
     * scene is only ever read, so the coils stay exactly as they were set — dragging the camera, changing the
     * lighting or exporting again cannot advance or alter them.
     * </p>
     */
    private static Result freeze(GtMultiblockEntry entry, Attempt attempt, String path, String fallbackReason,
        MultiblockEffectInstallation installation, MultiblockStructureParameters parameters,
        MultiblockFormedStateAdapter.Outcome formedState, long started) {
        MultiblockPreviewWorld world = attempt.world;
        Map<BlockPosition, Block> blocks = new LinkedHashMap<>(world.placedBlocks());
        Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
        int minimumX = Integer.MAX_VALUE;
        int minimumY = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumY = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (BlockPosition position : blocks.keySet()) {
            metadata.put(position, Integer.valueOf(world.metadataOf(position)));
            minimumX = Math.min(minimumX, position.x);
            minimumY = Math.min(minimumY, position.y);
            minimumZ = Math.min(minimumZ, position.z);
            maximumX = Math.max(maximumX, position.x);
            maximumY = Math.max(maximumY, position.y);
            maximumZ = Math.max(maximumZ, position.z);
        }
        BlockPosition minimum = new BlockPosition(minimumX, minimumY, minimumZ);
        BlockPosition maximum = new BlockPosition(maximumX, maximumY, maximumZ);

        // One pass, before the freeze: the running state is metadata, and nothing after this point writes it.
        GtHeatingCoilPlan coilPlan = GtHeatingCoilAdapter.plan(blocks, metadata);
        int coilSlots = coilPlan.size();
        int coilLit = 0;
        if (parameters != null && parameters.coilRuntime == GtCoilRuntimeState.WORKING) {
            coilLit = GtHeatingCoilAdapter.apply(coilPlan, GtCoilRuntimeState.WORKING, metadata);
        }
        // A beam is not metadata, so nothing is written here. This is only where the structure is asked which of
        // its blocks are beacons; the state is frozen by the scene, once per frame, because the vanilla renderer
        // advances the beam scale every time it draws one.
        BeaconBeamPlan beaconPlan = BeaconBeamAdapter.plan(blocks);

        if (world.journal()
            .tileEntityOverflows() > 0) {
            throw new StageFailure(
                STAGE_FREEZE,
                "Structure needed more than " + MAX_TILE_ENTITIES + " TileEntities",
                null);
        }
        logHatches(entry, world, parameters);
        Map<BlockPosition, NBTTagCompound> frozen = new LinkedHashMap<>();
        int failures = 0;
        for (Map.Entry<BlockPosition, TileEntity> tile : world.placedTileEntities()
            .entrySet()) {
            try {
                NBTTagCompound nbt = new NBTTagCompound();
                tile.getValue()
                    .writeToNBT(nbt);
                if (nbt.getString("id")
                    .isEmpty()) {
                    failures++;
                    continue;
                }
                frozen.put(tile.getKey(), nbt);
            } catch (RuntimeException | LinkageError failure) {
                failures++;
                WikiShot.LOG.warn(
                    "Structure TileEntity could not be frozen and is dropped from the scene: subject={}, "
                        + "stage=freeze, class={}, pos={}",
                    entry.subjectId,
                    tile.getValue()
                        .getClass()
                        .getName(),
                    tile.getKey(),
                    failure);
            }
        }

        Bounds3d bounds = bounds(entry, world, minimum, maximum, installation);
        List<String> debugLines = new ArrayList<>();
        // constructPlaced is reported next to blocks on purpose, and the two are not the same number. It is what
        // the machine's own construct placed, before the candidate fill pass ran; blocks is the finished picture.
        // The fill pass calls survivalConstruct, and some machines use that to build pieces construct never
        // touches, so the gap is the part of the picture construct did not produce. Printed on the construct path
        // only: a survival attempt measures the same number twice, where the path itself already says so.
        String constructPlaced = "construct".equals(path) ? ", constructPlaced=" + attempt.constructPlacedBlocks : "";
        debugLines.add(
            "Structure: blocks=" + blocks.size()
                + constructPlaced
                + ", tileNBT="
                + frozen.size()
                + (failures > 0 ? " (+" + failures + " dropped)" : "")
                + ", path="
                + path
                + ", iterations="
                + attempt.survivalIterations
                + ", filledCandidates="
                + attempt.filledCandidates
                + ", ignoredUpdates="
                + world.journal()
                    .ignoredWorldUpdates());
        // The variant and channel tiers are what the structure was actually asked for, and until now the drawer
        // never named them. It is the same identity string the cache key and every export name are built from.
        debugLines.add("Parameters: " + (parameters == null ? "defaults" : parameters.cacheKey()));
        debugLines.add("Controller: " + entry.implementationClass + " @meta " + entry.registryIndex);
        String customModels = describeCustomModels(blocks, metadata);
        if (!customModels.isEmpty()) debugLines.add("Custom models: " + customModels);
        if (formedState != null && formedState.interesting()) debugLines.add("Formed state: " + formedState);
        if (coilSlots > 0) {
            debugLines.add(
                "Coils: slots=" + coilSlots
                    + ", state="
                    + (parameters == null ? GtCoilRuntimeState.DEFAULT : parameters.coilRuntime)
                    + ", switched="
                    + coilLit
                    + ", offset="
                    + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET);
        }
        if (beaconPlan.supported()) {
            debugLines.add(
                "Beacons: count=" + beaconPlan.size()
                    + ", state="
                    + (parameters == null ? BeaconBeamState.DEFAULT : parameters.beaconBeam)
                    + ", covered="
                    + beaconPlan.blockedCount()
                    + ", reachable="
                    + beaconPlan.lightableCount()
                    + " (reach "
                    + BeaconBeamPlan.BEAM_REACH
                    + " not framed)");
            for (String note : beaconPlan.describe()) debugLines.add("Beacon note: " + note);
        }
        if (!fallbackReason.isEmpty()) {
            // Surfaced, not hidden: a survival result is a compatibility fallback and may be incomplete.
            debugLines.add("Structure fallback: " + fallbackReason);
        }
        if (installation != null) {
            debugLines.add(
                "Effect: carriers=" + installation.carriers()
                    .size()
                    + ", hiddenBlocks="
                    + installation.hiddenBlocks()
                    + ", refrozenPerFrame="
                    + installation.refreezePositions()
                        .size()
                    + ", compat="
                    + installation.usedCompatibilityAdapter());
            for (String note : installation.notes()) debugLines.add("Effect note: " + note);
        }

        // Nothing in a stopped machine advances its own animation fields while being drawn, and re-reading
        // hundreds of GregTech NBT blobs every frame would be ruinous. A running machine restores only the
        // carriers its effect named, never the structure.
        SyntheticBlockScene scene = new SyntheticBlockScene(
            entry.subjectId,
            minimum,
            maximum,
            blocks,
            metadata,
            frozen,
            bounds,
            debugLines,
            false,
            installation == null ? java.util.Collections.<BlockPosition>emptySet() : installation.refreezePositions());
        // Wrapped, not rebuilt: the scene keeps its own per-frame policy and the beam layer only adds a fixed
        // clock and a re-freeze. A machine with no beacons, or with the switch off, is handed over untouched.
        BlockScene renderedScene = scene;
        if (beaconPlan.supported() && parameters != null && parameters.beaconBeam == BeaconBeamState.ON) {
            renderedScene = new BeaconBeamScene(scene, beaconPlan, parameters.beaconBeam);
        }
        // The rotor layer is deliberately not added here, although the beam layer is. This result is cached and
        // shared between sessions, and the rotor layer carries session-scoped state — the world whose overlay table
        // it registered into — because that table is global and keyed by world instance. A cached wrapper would let
        // a second session mistake the first session's registration for its own and then unregister the first
        // session's world. It is put on per session instead, in GtMultiblockModule.openSession, so what is returned
        // and cached here stays safe to share.
        long buildMillis = (System.nanoTime() - started) / 1_000_000L;
        WikiShot.LOG.info(
            "GT multiblock built: module={}, subject={}, stage={}, path={}, authoritative={}, fallbackReason={}, "
                + "blocks={}, tileEntities={}, frozen={}, dropped={}, survivalIterations={}, filledCandidates={}, "
                + "effect={}, effectCarriers={}, hiddenBlocks={}, coils={}, coilLit={}, blockWrites={}, "
                + "ignoredUpdates={}, "
                + "box=({},{},{})-({},{},{}), buildMs={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            STAGE_PREPARE_SESSION,
            path,
            Boolean.valueOf(fallbackReason.isEmpty()),
            fallbackReason.isEmpty() ? "-" : fallbackReason,
            blocks.size(),
            world.placedTileEntities()
                .size(),
            frozen.size(),
            failures,
            attempt.survivalIterations,
            attempt.filledCandidates,
            installation == null ? "-" : effectId(entry),
            Integer.valueOf(
                installation == null ? 0
                    : installation.carriers()
                        .size()),
            Integer.valueOf(installation == null ? 0 : installation.hiddenBlocks()),
            Integer.valueOf(coilSlots),
            Integer.valueOf(coilLit),
            world.journal()
                .blockWrites(),
            world.journal()
                .ignoredWorldUpdates(),
            minimum.x,
            minimum.y,
            minimum.z,
            maximum.x,
            maximum.y,
            maximum.z,
            buildMillis);
        return new Result(
            renderedScene,
            path,
            fallbackReason,
            blocks.size(),
            world.placedTileEntities()
                .size(),
            frozen.size(),
            attempt.survivalIterations,
            attempt.filledCandidates,
            installation == null ? "" : effectId(entry),
            installation == null ? 0
                : installation.refreezePositions()
                    .size(),
            installation == null ? 0 : installation.hiddenBlocks(),
            coilSlots,
            coilLit,
            buildMillis);
    }

    private static String effectId(GtMultiblockEntry entry) {
        MultiblockRunningEffect effect = MultiblockRunningEffectRegistry.find(entry);
        return effect == null ? "-" : effect.id();
    }

    /**
     * Frames the union of every placed block and every TileEntity that draws outside its own cell.
     *
     * <p>
     * A TESR declares how far it paints through {@code getRenderBoundingBox()}, and ignoring that would clip
     * anything a machine draws beyond its blocks. Not every such box is a framing hint though: some are infinite
     * and some are deliberately enormous so the renderer survives being far off-screen. A box is therefore taken
     * only when it is finite and no more than {@link #MAX_TESR_BOUNDS_MARGIN} blocks larger than the structure on
     * every axis; anything else is rejected with a log line rather than shrinking the machine to a dot.
     * </p>
     */
    private static Bounds3d bounds(GtMultiblockEntry entry, MultiblockPreviewWorld world, BlockPosition minimum,
        BlockPosition maximum, MultiblockEffectInstallation installation) {
        double minX = 0.0D;
        double minY = 0.0D;
        double minZ = 0.0D;
        double maxX = maximum.x - minimum.x + 1.0D;
        double maxY = maximum.y - minimum.y + 1.0D;
        double maxZ = maximum.z - minimum.z + 1.0D;
        double limitX = maxX + MAX_TESR_BOUNDS_MARGIN;
        double limitY = maxY + MAX_TESR_BOUNDS_MARGIN;
        double limitZ = maxZ + MAX_TESR_BOUNDS_MARGIN;
        int accepted = 0;
        int rejected = 0;
        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        for (TileEntity tileEntity : world.placedTileEntities()
            .values()) {
            AxisAlignedBB box;
            try {
                if (dispatcher == null || !dispatcher.hasSpecialRenderer(tileEntity)) continue;
                box = tileEntity.getRenderBoundingBox();
            } catch (RuntimeException | LinkageError ignored) {
                rejected++;
                continue;
            }
            if (box == null) continue;
            double localMinX = box.minX - minimum.x;
            double localMinY = box.minY - minimum.y;
            double localMinZ = box.minZ - minimum.z;
            double localMaxX = box.maxX - minimum.x;
            double localMaxY = box.maxY - minimum.y;
            double localMaxZ = box.maxZ - minimum.z;
            if (!finite(localMinX, localMinY, localMinZ, localMaxX, localMaxY, localMaxZ)
                || localMaxX - localMinX > limitX
                || localMaxY - localMinY > limitY
                || localMaxZ - localMinZ > limitZ) {
                rejected++;
                continue;
            }
            accepted++;
            minX = Math.min(minX, localMinX);
            minY = Math.min(minY, localMinY);
            minZ = Math.min(minZ, localMinZ);
            maxX = Math.max(maxX, localMaxX);
            maxY = Math.max(maxY, localMaxY);
            maxZ = Math.max(maxZ, localMaxZ);
        }
        if (rejected > 0) {
            WikiShot.LOG.info(
                "Structure framing ignored {} unusable TileEntity render bounds (accepted {}): subject={}, stage={}",
                Integer.valueOf(rejected),
                Integer.valueOf(accepted),
                entry.subjectId,
                STAGE_BOUNDS);
        }
        // The effect's own finite box, unioned unconditionally. It exists precisely because the native boxes of
        // these carriers are unusable as framing hints and were rejected above: an infinite one for the space
        // elevator cable, a 122-block one for the Forge of Gods star. Without this the climber and the star are
        // cropped out of a picture that is otherwise correct.
        double[] declared = installation == null ? null : installation.declaredRenderBounds();
        if (declared != null && finite(declared)) {
            minX = Math.min(minX, declared[0] - minimum.x);
            minY = Math.min(minY, declared[1] - minimum.y);
            minZ = Math.min(minZ, declared[2] - minimum.z);
            maxX = Math.max(maxX, declared[3] - minimum.x);
            maxY = Math.max(maxY, declared[4] - minimum.y);
            maxZ = Math.max(maxZ, declared[5] - minimum.z);
        }
        return new Bounds3d(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Names the blocks in a finished scene that draw themselves rather than as ordinary cubes.
     *
     * <p>
     * This exists because of a triage that took a bytecode session to settle. A preview of the Extreme Entity
     * Crusher looked as though its diamond spikes had been placed in the wrong place; they had not, and the block
     * data was exact. What the spikes actually are is
     * {@code ExtraUtilities:spike_base_diamond} at metadata 0, and {@code RenderBlockSpike} reads
     * {@code side = meta % 6} and collapses the four corners of that face to a point — so metadata 0 is a
     * <em>downward</em> spike whose flat base plate is the top face of its own cell. Nothing about that is
     * visible from a screenshot, and nothing in the preview said which blocks were even drawn by a third party.
     * </p>
     *
     * <p>
     * So the answer is reported instead of having to be excavated: every block whose render type is outside
     * vanilla's range is drawn by an {@code ISimpleBlockRenderingHandler} some mod registered, and its model is
     * that mod's business — usually keyed on exactly the metadata printed here. A short list is enough; this is a
     * pointer for a person, not an inventory.
     * </p>
     *
     * <p>
     * Vanilla's own render types run to the low forties and FML hands third-party ids out above them, so the
     * threshold only has to separate "vanilla drew this" from "a mod drew this"; being one or two off would cost
     * an extra line in a debug drawer and nothing else.
     * </p>
     */
    private static String describeCustomModels(Map<BlockPosition, Block> blocks, Map<BlockPosition, Integer> metadata) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map.Entry<BlockPosition, Block> placed : blocks.entrySet()) {
            Block block = placed.getValue();
            if (block == null) continue;
            int renderType;
            try {
                renderType = block.getRenderType();
            } catch (RuntimeException | LinkageError unreadable) {
                continue;
            }
            if (renderType <= LAST_VANILLA_RENDER_TYPE) continue;
            Integer meta = metadata.get(placed.getKey());
            String name = Block.blockRegistry.getNameForObject(block);
            String key = (name == null ? block.getClass()
                .getName() : name) + "@" + (meta == null ? 0 : meta.intValue()) + " (renderType=" + renderType + ")";
            Integer previous = counts.get(key);
            counts.put(key, Integer.valueOf(previous == null ? 1 : previous.intValue() + 1));
        }
        if (counts.isEmpty()) return "";
        StringBuilder summary = new StringBuilder();
        int listed = 0;
        for (Map.Entry<String, Integer> count : counts.entrySet()) {
            if (listed == MAX_CUSTOM_MODELS_REPORTED) {
                summary.append(", and ")
                    .append(counts.size() - listed)
                    .append(" more");
                break;
            }
            if (listed > 0) summary.append(", ");
            summary.append(count.getKey())
                .append(" x")
                .append(count.getValue());
            listed++;
        }
        return summary.toString();
    }

    private static boolean finite(double... values) {
        for (double value : values) {
            if (Double.isNaN(value) || Double.isInfinite(value)) return false;
        }
        return true;
    }

    /**
     * Builds the subject through the preferred preview protocol and fingerprints the resulting blocks.
     *
     * <p>
     * This is how the module learns which values of the structure-variant parameter actually produce different
     * structures instead of guessing a range. With BlockRenderer6343 present, survival-constructable machines use
     * the same NEI-compatible path here and in the final scene; otherwise the probe retains the construct path.
     * </p>
     *
     * @return the fingerprint, or {@code 0} when the build failed at any stage
     */
    static long probeFingerprint(World source, GtMultiblockEntry entry, MultiblockStructureParameters parameters) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return 0L;
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld world = new MultiblockPreviewWorld(source, journal, PROBE_TILE_ENTITIES);
        try {
            Object controller = placeController(world, entry, access);
            ItemStack trigger = applyParameters(access, parameters);
            applyProtocolDefaults(access, entry, trigger);
            previewHook(access, controller, trigger, true);
            runPreferredProtocol(access, entry, controller, trigger, world, journal);
            previewHook(access, controller, trigger, false);
            return world.contentFingerprint();
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Structure parameter probe failed: subject={}, parameters={}, reason={}",
                entry.subjectId,
                parameters,
                String.valueOf(failure.getMessage()));
            return 0L;
        }
    }

    /**
     * Asks one built structure which of its blocks are heating coils.
     *
     * <p>
     * This is the only place the running-state parameter is decided, and it decides it from the blocks themselves:
     * one ordinary preview build is run, the result is scanned for blocks the machine's own structure check
     * would accept as a coil ({@code IHeatingCoil}), and the positions found are the answer. No controller class,
     * machine id or coordinate list takes part, which is what makes the feature general rather than a table of
     * machines somebody has to keep up to date — and what keeps it honest for a machine nobody has looked at.
     * </p>
     *
     * @return the plan, or {@code null} when the structure could not be built, because "the build failed" and
     *         "this machine has no coils" are different answers and only the second one may be remembered
     */
    static GtHeatingCoilPlan probeCoils(World source, GtMultiblockEntry entry,
        MultiblockStructureParameters parameters) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return null;
        if (GtHeatingCoilAccess.resolved() == null) return GtHeatingCoilPlan.empty();
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld world = new MultiblockPreviewWorld(source, journal, PROBE_TILE_ENTITIES);
        try {
            Object controller = placeController(world, entry, access);
            ItemStack trigger = applyParameters(access, parameters);
            applyProtocolDefaults(access, entry, trigger);
            previewHook(access, controller, trigger, true);
            runPreferredProtocol(access, entry, controller, trigger, world, journal);
            previewHook(access, controller, trigger, false);
            Map<BlockPosition, Block> blocks = world.placedBlocks();
            if (blocks.isEmpty()) return null;
            Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
            for (BlockPosition position : blocks.keySet()) {
                metadata.put(position, Integer.valueOf(world.metadataOf(position)));
            }
            return GtHeatingCoilAdapter.plan(blocks, metadata);
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Coil probe failed: subject={}, parameters={}, reason={}",
                entry.subjectId,
                parameters,
                String.valueOf(failure.getMessage()));
            return null;
        }
    }

    /**
     * Asks one built structure whether it contains vanilla beacons.
     *
     * <p>
     * Same shape as {@link #probeCoils} and for the same reason: the answer comes from the blocks a real
     * preview protocol produced, not from a list of machines. Beacons are recognised by the block itself, which
     * is the same test the game uses to give the position a beacon TileEntity at all, so a machine added to the
     * pack next week is handled without anybody editing anything.
     * </p>
     *
     * @return the plan, or {@code null} when the structure could not be built
     */
    static BeaconBeamPlan probeBeacons(World source, GtMultiblockEntry entry,
        MultiblockStructureParameters parameters) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return null;
        if (VanillaBeaconAccess.resolved() == null) return BeaconBeamPlan.empty();
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld world = new MultiblockPreviewWorld(source, journal, PROBE_TILE_ENTITIES, true);
        try {
            Object controller = placeController(world, entry, access);
            ItemStack trigger = applyParameters(access, parameters);
            applyProtocolDefaults(access, entry, trigger);
            previewHook(access, controller, trigger, true);
            runPreferredProtocol(access, entry, controller, trigger, world, journal);
            previewHook(access, controller, trigger, false);
            Map<BlockPosition, Block> blocks = world.placedBlocks();
            if (blocks.isEmpty()) return null;
            return BeaconBeamAdapter.plan(blocks);
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Beacon probe failed: subject={}, parameters={}, reason={}",
                entry.subjectId,
                parameters,
                String.valueOf(failure.getMessage()));
            return null;
        }
    }

    /**
     * Discovers which StructureLib channels a machine actually reads, by letting it ask.
     *
     * <p>
     * One ordinary preview build is run with an instrumented trigger whose {@code channels} compound records every
     * name {@code ChannelDataAccessor} looks up. Apart from NEI's hidden {@code gt_hatch=1} default, lookups miss
     * and the machine falls through to the stack size exactly as it would with a plain trigger: the structure
     * produced is identical, only now it has told us its channel names. That is the whole discovery mechanism — no
     * per-channel probing to find out <em>whether</em> a channel matters, and no reflection into StructureLib's
     * structure elements.
     * </p>
     *
     * @return the channel names the structure asked about, possibly empty; never null
     */
    static java.util.Set<String> observeChannels(World source, GtMultiblockEntry entry, int triggerStackSize) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return java.util.Collections.emptySet();
        WorldMutationJournal journal = new WorldMutationJournal(MAX_BLOCK_WRITES);
        MultiblockPreviewWorld world = new MultiblockPreviewWorld(source, journal, PROBE_TILE_ENTITIES);
        try {
            Object controller = placeController(world, entry, access);
            StructureTrigger.Observed observed = StructureTrigger.observing(access.hologramItem(), triggerStackSize);
            applyProtocolDefaults(access, entry, observed.trigger);
            previewHook(access, controller, observed.trigger, true);
            runPreferredProtocol(access, entry, controller, observed.trigger, world, journal);
            previewHook(access, controller, observed.trigger, false);
            return observed.observedChannels();
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.info(
                "Structure channel observation failed: subject={}, stage={}, reason={}",
                entry.subjectId,
                STAGE_OBSERVE_CHANNELS,
                String.valueOf(failure.getMessage()));
            return java.util.Collections.emptySet();
        }
    }

    /** The budgets, named exactly: the millisecond figure bounds the survival loop, not a construct call. */
    static String describeBudgets() {
        return String.format(
            Locale.ROOT,
            "blockWrites<=%d, tileEntities<=%d, survivalIterations<=%d, survivalLoopMs<=%d",
            Integer.valueOf(MAX_BLOCK_WRITES),
            Integer.valueOf(MAX_TILE_ENTITIES),
            Integer.valueOf(MAX_SURVIVAL_ITERATIONS),
            Long.valueOf(MAX_SURVIVAL_LOOP_MILLIS));
    }
}
