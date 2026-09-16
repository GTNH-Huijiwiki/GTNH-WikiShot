package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.wikishot.selection.BlockPosition;

/**
 * Offline verification of the coil running state.
 *
 * <p>
 * This pack has no test source set and no JUnit reachable offline, so the checks live here instead: they touch
 * nothing but {@link GtHeatingCoilPlan}, {@link GtCoilRuntimeState} and {@link MultiblockStructureParameters},
 * none of which import Minecraft, and they can therefore be compiled and run with nothing but a JDK:
 * </p>
 *
 * <pre>
 * javac -d out -cp build/classes/java/main \
 *   src/main/java/dev/wikishot/selection/BlockPosition.java \
 *   src/main/java/dev/wikishot/client/module/GtCoilRuntimeState.java \
 *   src/main/java/dev/wikishot/client/module/GtHeatingCoilPlan.java \
 *   src/main/java/dev/wikishot/client/module/MultiblockStructureParameters.java \
 *   src/main/java/dev/wikishot/client/module/GtCoilRuntimeChecks.java
 * java -cp out dev.wikishot.client.module.GtCoilRuntimeChecks
 * </pre>
 *
 * <p>
 * Nothing in the game calls this. It exists so that the one number the feature depends on — the active metadata
 * offset — and the round trip that keeps a stopped machine untouched are proved by something that runs, not by
 * an argument in a comment.
 * </p>
 */
final class GtCoilRuntimeChecks {

    private static final BlockPosition CASING = new BlockPosition(0, 64, 0);
    private static final BlockPosition COIL_KANTHAL = new BlockPosition(1, 64, 0);
    private static final BlockPosition COIL_HSSG = new BlockPosition(1, 64, 1);
    private static final BlockPosition COIL_ETERNAL = new BlockPosition(1, 64, 2);

    private final List<String> failures = new ArrayList<>();

    private GtCoilRuntimeChecks() {}

    /** Runs every check. An empty list means all of them passed. */
    static List<String> run() {
        GtCoilRuntimeChecks checks = new GtCoilRuntimeChecks();
        checks.stoppedAndWorkingDiffer();
        checks.onlyCoilPositionsChange();
        checks.structureWithoutCoilsIsNotSupported();
        checks.everyCoilKeepsItsTier();
        checks.roundTripLeavesNothingBehind();
        checks.repeatedScanIsStable();
        checks.repeatedApplyIsStable();
        checks.stateEntersCacheKeyAndExportName();
        checks.stoppedKeepsTheOriginalKeys();
        checks.outOfRangeMetadataIsIgnored();
        checks.alreadyActiveMetadataIsNormalised();
        checks.emptyAndNullInputsAreSafe();
        return Collections.unmodifiableList(new ArrayList<>(checks.failures));
    }

    public static void main(String[] arguments) {
        List<String> failures = run();
        if (failures.isEmpty()) {
            System.out.println("PASS: all coil runtime checks");
            return;
        }
        for (String failure : failures) System.out.println("FAIL: " + failure);
        System.exit(1);
    }

    /** A stopped build and a working build of the same structure are not the same picture. */
    private void stoppedAndWorkingDiffer() {
        GtHeatingCoilPlan plan = coilPlan();
        Map<BlockPosition, Integer> stopped = metadataOf(coilPlan());
        Map<BlockPosition, Integer> working = metadataOf(coilPlan());
        plan.applyTo(stopped, GtCoilRuntimeState.STOPPED);
        int changed = plan.applyTo(working, GtCoilRuntimeState.WORKING);
        expect("working state changes the coils", changed == 3, "changed=" + changed);
        expect(
            "stopped and working freeze differently",
            !stopped.equals(working),
            "stopped=" + stopped + " working=" + working);
    }

    /** Only coil positions move; a casing next to them keeps its metadata exactly. */
    private void onlyCoilPositionsChange() {
        GtHeatingCoilPlan plan = coilPlan();
        Map<BlockPosition, Integer> working = metadataOf(plan);
        plan.applyTo(working, GtCoilRuntimeState.WORKING);
        expect(
            "casing metadata unchanged",
            Integer.valueOf(9)
                .equals(working.get(CASING)),
            "casing=" + working.get(CASING));
        expect(
            "coil one changed",
            Integer.valueOf(1 + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET)
                .equals(working.get(COIL_KANTHAL)),
            "kanthal=" + working.get(COIL_KANTHAL));
        expect(
            "coil two changed",
            Integer.valueOf(5 + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET)
                .equals(working.get(COIL_HSSG)),
            "hssg=" + working.get(COIL_HSSG));
    }

    /** A structure with no coils has nothing to switch, so no parameter is offered for it. */
    private void structureWithoutCoilsIsNotSupported() {
        GtHeatingCoilPlan plan = GtHeatingCoilPlan
            .scan(new BlockPosition[] { CASING, COIL_KANTHAL }, new boolean[] { false, false }, new int[] { 9, 1 });
        expect("no coils means unsupported", !plan.supported(), plan.toString());
        expect("no coils means no slots", plan.size() == 0, plan.toString());
        Map<BlockPosition, Integer> metadata = metadataOf(plan);
        expect("applying an empty plan changes nothing", plan.applyTo(metadata, GtCoilRuntimeState.WORKING) == 0, "");
    }

    /** Working coils keep their tier: three different coils must not collapse into one kind. */
    private void everyCoilKeepsItsTier() {
        GtHeatingCoilPlan plan = coilPlan();
        Map<BlockPosition, Integer> working = metadataOf(plan);
        plan.applyTo(working, GtCoilRuntimeState.WORKING);
        int kanthal = working.get(COIL_KANTHAL)
            .intValue();
        int hssg = working.get(COIL_HSSG)
            .intValue();
        int eternal = working.get(COIL_ETERNAL)
            .intValue();
        expect(
            "tiers stay distinct",
            kanthal != hssg && hssg != eternal && kanthal != eternal,
            kanthal + "/" + hssg + "/" + eternal);
        expect(
            "working metadata is the coil's own tier plus the proven offset",
            kanthal == 1 + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET
                && hssg == 5 + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET
                && eternal == GtHeatingCoilPlan.MAX_COIL_METADATA + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET,
            kanthal + "/" + hssg + "/" + eternal);
    }

    /** Stopped after working is byte-for-byte the structure construct produced. */
    private void roundTripLeavesNothingBehind() {
        GtHeatingCoilPlan plan = coilPlan();
        Map<BlockPosition, Integer> metadata = metadataOf(plan);
        Map<BlockPosition, Integer> original = new LinkedHashMap<>(metadata);
        plan.applyTo(metadata, GtCoilRuntimeState.WORKING);
        plan.applyTo(metadata, GtCoilRuntimeState.STOPPED);
        expect("round trip restores the original metadata", original.equals(metadata), metadata.toString());
    }

    /** The same build scanned twice yields the same plan, which is what makes a frozen scene reproducible. */
    private void repeatedScanIsStable() {
        GtHeatingCoilPlan first = coilPlan();
        GtHeatingCoilPlan second = coilPlan();
        expect(
            "same plan twice",
            first.toString()
                .equals(second.toString()),
            first + " vs " + second);
        Map<BlockPosition, Integer> once = metadataOf(first);
        Map<BlockPosition, Integer> twice = metadataOf(second);
        first.applyTo(once, GtCoilRuntimeState.WORKING);
        second.applyTo(twice, GtCoilRuntimeState.WORKING);
        expect("same frozen result twice", once.equals(twice), once + " vs " + twice);
    }

    /** Applying the same state twice changes nothing the second time. */
    private void repeatedApplyIsStable() {
        GtHeatingCoilPlan plan = coilPlan();
        Map<BlockPosition, Integer> metadata = metadataOf(plan);
        plan.applyTo(metadata, GtCoilRuntimeState.WORKING);
        expect("second apply is a no-op", plan.applyTo(metadata, GtCoilRuntimeState.WORKING) == 0, metadata.toString());
        expect(
            "stopped after working changes every coil back",
            plan.applyTo(metadata, GtCoilRuntimeState.STOPPED) == 3,
            metadata.toString());
    }

    /** The state reaches the cache key and the export stem, so the two pictures cannot overwrite each other. */
    private void stateEntersCacheKeyAndExportName() {
        MultiblockStructureParameters stopped = parameters(GtCoilRuntimeState.STOPPED);
        MultiblockStructureParameters working = parameters(GtCoilRuntimeState.WORKING);
        expect(
            "cache keys differ between states",
            !stopped.cacheKey()
                .equals(working.cacheKey()),
            stopped.cacheKey() + " vs " + working.cacheKey());
        expect(
            "export stems differ between states",
            !stopped.exportSummary()
                .equals(working.exportSummary()),
            stopped.exportSummary() + " vs " + working.exportSummary());
        expect(
            "working cache key carries the state",
            working.cacheKey()
                .contains(GtCoilRuntimeState.WORKING.cacheToken()),
            working.cacheKey());
        expect(
            "working export stem carries the state",
            working.exportSummary()
                .contains(GtCoilRuntimeState.WORKING.exportToken()),
            working.exportSummary());
    }

    /** A stopped machine's keys and names are exactly what they were before the feature existed. */
    private void stoppedKeepsTheOriginalKeys() {
        MultiblockStructureParameters stopped = parameters(GtCoilRuntimeState.STOPPED);
        expect("stopped cache key unchanged", "v3|glass=2".equals(stopped.cacheKey()), stopped.cacheKey());
        expect("stopped export stem unchanged", "v3-glas2".equals(stopped.exportSummary()), stopped.exportSummary());
    }

    /** Metadata that is not a coil tier is left alone rather than guessed at. */
    private void outOfRangeMetadataIsIgnored() {
        GtHeatingCoilPlan plan = GtHeatingCoilPlan.scan(
            new BlockPosition[] { new BlockPosition(2, 64, 0), new BlockPosition(2, 64, 1) },
            new boolean[] { true, true },
            new int[] { GtHeatingCoilPlan.MAX_COIL_METADATA + 1, 40 });
        expect("metadata above the coil range is ignored", !plan.supported(), plan.toString());
    }

    /** A coil that already carries the active metadata is recognised, and reverted to its own tier. */
    private void alreadyActiveMetadataIsNormalised() {
        GtHeatingCoilPlan plan = GtHeatingCoilPlan.scan(
            new BlockPosition[] { COIL_KANTHAL },
            new boolean[] { true },
            new int[] { 1 + GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET });
        expect("already active coil is recognised", plan.supported(), plan.toString());
        expect(
            "already active coil normalises to its tier",
            plan.baseMetadata(0) == 1,
            Integer.toString(plan.baseMetadata(0)));
    }

    /** Nothing here throws on degenerate input, because a build that places nothing is a legal build. */
    private void emptyAndNullInputsAreSafe() {
        expect(
            "null arrays are safe",
            !GtHeatingCoilPlan.scan(null, null, null)
                .supported(),
            "");
        expect(
            "empty arrays are safe",
            !GtHeatingCoilPlan.scan(new BlockPosition[0], new boolean[0], new int[0])
                .supported(),
            "");
        expect(
            "empty plan is safe to apply",
            GtHeatingCoilPlan.empty()
                .applyTo(null, GtCoilRuntimeState.WORKING) == 0,
            "");
    }

    private void expect(String what, boolean condition, String detail) {
        if (condition) return;
        failures.add(what + (detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    /** One fake structure: one ordinary casing plus three coils at three different tiers. */
    private static GtHeatingCoilPlan coilPlan() {
        return GtHeatingCoilPlan.scan(
            new BlockPosition[] { CASING, COIL_KANTHAL, COIL_HSSG, COIL_ETERNAL },
            new boolean[] { false, true, true, true },
            new int[] { 9, 1, 5, GtHeatingCoilPlan.MAX_COIL_METADATA });
    }

    private static Map<BlockPosition, Integer> metadataOf(GtHeatingCoilPlan plan) {
        Map<BlockPosition, Integer> metadata = new LinkedHashMap<>();
        metadata.put(CASING, Integer.valueOf(9));
        for (int index = 0; index < plan.size(); index++) {
            metadata.put(plan.position(index), Integer.valueOf(plan.baseMetadata(index)));
        }
        return metadata;
    }

    private static MultiblockStructureParameters parameters(GtCoilRuntimeState state) {
        Map<String, Integer> channels = new LinkedHashMap<>();
        channels.put("glass", Integer.valueOf(2));
        return new MultiblockStructureParameters(3, channels, false, state);
    }
}
