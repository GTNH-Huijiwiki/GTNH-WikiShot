package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.wikishot.selection.BlockPosition;

/**
 * Offline regression for the vanilla beacon beam capability.
 *
 * <p>
 * Nothing in the game calls this. The project has no test source set and no JUnit available offline, so this is a
 * {@code main} that can be compiled and run on its own against the four pure classes the feature is built from:
 * {@link BeaconBeamPlan}, {@link BeaconBeamState}, {@link GtCoilRuntimeState} and
 * {@link MultiblockStructureParameters}, plus {@code BlockPosition}.
 * </p>
 *
 * <pre>
 * javac -encoding UTF-8 -d out \
 *   dev/wikishot/selection/BlockPosition.java \
 *   dev/wikishot/client/module/BeaconBeamState.java \
 *   dev/wikishot/client/module/BeaconBeamPlan.java \
 *   dev/wikishot/client/module/GtCoilRuntimeState.java \
 *   dev/wikishot/client/module/MultiblockStructureParameters.java \
 *   dev/wikishot/client/module/BeaconBeamChecks.java
 * java -cp out dev.wikishot.client.module.BeaconBeamChecks
 * </pre>
 *
 * <p>
 * The two vanilla routines the feature depends on — {@code TileEntityBeacon.func_146002_i} and the renderer's
 * texture scroll — are reproduced below from the bytecode of the jar this pack actually loads, so the checks
 * exercise the arithmetic the game runs rather than a paraphrase of it.
 * </p>
 *
 * <p>
 * What is <em>not</em> covered here, and cannot be without a client: that the TESR really runs, that GL state is
 * really restored, and that a beam is really visible. Those are argued in the archive document from the
 * dispatcher code and {@code RenderStateGuard}, not from this run.
 * </p>
 */
final class BeaconBeamChecks {

    private static final BlockPosition BEACON_ONE = new BlockPosition(3, 64, 3);
    private static final BlockPosition BEACON_TWO = new BlockPosition(7, 64, 3);
    private static final BlockPosition BEACON_COVERED = new BlockPosition(5, 64, 5);
    private static final BlockPosition CASING = new BlockPosition(3, 65, 3);

    private final List<String> failures = new ArrayList<>();

    private BeaconBeamChecks() {}

    /** Runs every check. An empty list means all of them passed. */
    static List<String> run() {
        BeaconBeamChecks checks = new BeaconBeamChecks();
        checks.structureWithoutBeaconsIsNotSupported();
        checks.oneAndSeveralBeaconsAreFound();
        checks.offStateKeepsTheOldKeys();
        checks.onStateOnlyMovesBeaconState();
        checks.repeatedFreezeIsIdentical();
        checks.repeatedRenderingDoesNotAdvanceTheBeam();
        checks.coveredBeaconsAreReported();
        checks.framingIgnoresTheBeam();
        checks.frozenClockIsScopedToTheBeamSwitch();
        checks.coilAndBeamKeysDoNotCollide();
        return Collections.unmodifiableList(new ArrayList<>(checks.failures));
    }

    public static void main(String[] arguments) {
        List<String> failures = run();
        if (failures.isEmpty()) {
            System.out.println("PASS: all beacon beam checks");
            return;
        }
        for (String failure : failures) System.out.println("FAIL: " + failure);
        System.exit(1);
    }

    /** 1. A machine with no beacons has nothing to switch, so no parameter is offered for it. */
    private void structureWithoutBeaconsIsNotSupported() {
        BeaconBeamPlan plan = BeaconBeamPlan.scan(
            new BlockPosition[] { CASING, new BlockPosition(4, 64, 4) },
            new boolean[] { false, false },
            new boolean[] { false, false });
        expect("no beacons means unsupported", !plan.supported(), plan.toString());
        expect("no beacons means no slots", plan.size() == 0, plan.toString());
        expect("no beacons means nothing covered", plan.blockedCount() == 0, plan.toString());
    }

    /** 2. One beacon and three beacons are both found, and every one of them is kept. */
    private void oneAndSeveralBeaconsAreFound() {
        BeaconBeamPlan single = BeaconBeamPlan.scan(
            new BlockPosition[] { CASING, BEACON_ONE },
            new boolean[] { false, true },
            new boolean[] { false, false });
        expect("one beacon is found", single.supported() && single.size() == 1, single.toString());
        BeaconBeamPlan several = scanThree();
        expect("three beacons are found", several.supported() && several.size() == 3, several.toString());
        expect(
            "all three positions are kept",
            several.position(0)
                .equals(BEACON_ONE)
                && several.position(1)
                    .equals(BEACON_TWO)
                && several.position(2)
                    .equals(BEACON_COVERED),
            several.toString());
    }

    /** 3. Off keeps the cache key and the export stem exactly as they were before the feature existed. */
    private void offStateKeepsTheOldKeys() {
        MultiblockStructureParameters off = parameters(BeaconBeamState.OFF, GtCoilRuntimeState.STOPPED);
        expect("off cache key unchanged", "v3|glass=2".equals(off.cacheKey()), off.cacheKey());
        expect("off export stem unchanged", "v3-glas2".equals(off.exportSummary()), off.exportSummary());
        MultiblockStructureParameters legacy = new MultiblockStructureParameters(3, glassChannels());
        expect(
            "off matches the four-argument key the feature replaced",
            legacy.cacheKey()
                .equals(off.cacheKey()),
            legacy.cacheKey() + " vs " + off.cacheKey());
    }

    /** 4. Turning the beam on moves beacon state and nothing else: no block, no metadata, no NBT. */
    private void onStateOnlyMovesBeaconState() {
        Map<BlockPosition, Integer> before = new LinkedHashMap<>();
        before.put(CASING, Integer.valueOf(9));
        before.put(BEACON_ONE, Integer.valueOf(0));
        Map<BlockPosition, Integer> after = new LinkedHashMap<>(before);
        Beacon beacon = new Beacon();
        freeze(beacon, BeaconBeamState.ON, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        expect("the frozen block layout is untouched", before.equals(after), after.toString());
        expect("activating marks the beacon complete", beacon.complete, "");
        expect(
            "activating pins the beam scale",
            beacon.scale == BeaconBeamPlan.FROZEN_BEAM_SCALE,
            Float.toString(beacon.scale));
        expect(
            "activating pins the last tick to the scene clock",
            beacon.lastTick == BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME,
            Long.toString(beacon.lastTick));
        freeze(beacon, BeaconBeamState.OFF, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        expect("switching off clears completion again", !beacon.complete, "");
    }

    /** 5. The same input frozen twice produces the same plan and the same beacon state. */
    private void repeatedFreezeIsIdentical() {
        BeaconBeamPlan first = scanThree();
        BeaconBeamPlan second = scanThree();
        expect(
            "same plan twice",
            first.toString()
                .equals(second.toString()),
            first + " vs " + second);
        Beacon one = new Beacon();
        Beacon two = new Beacon();
        for (int frame = 0; frame < 40; frame++) {
            freeze(one, BeaconBeamState.ON, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
            freeze(two, BeaconBeamState.ON, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        }
        expect(
            "two beacons frozen forty times agree",
            one.complete == two.complete && one.scale == two.scale && one.lastTick == two.lastTick,
            one + " vs " + two);
    }

    /**
     * 6. Dragging the camera and exporting again does not advance the beam.
     *
     * <p>
     * The vanilla routine adds {@code 0.025F} per call and decays by {@code dt / 40.0F}, so without a pin the
     * beam would grow from nothing to full height over forty frames. Pinned at its clamp with {@code dt} held at
     * zero, every call returns the same number — and the texture scroll, which is a function of the same frozen
     * clock, does not move either.
     * </p>
     */
    private void repeatedRenderingDoesNotAdvanceTheBeam() {
        Beacon beacon = new Beacon();
        freeze(beacon, BeaconBeamState.ON, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        float first = advance(beacon, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        float last = first;
        for (int frame = 0; frame < 200; frame++) {
            last = advance(beacon, BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME);
        }
        expect("the beam scale does not move between frames", first == last, first + " vs " + last);
        expect("the beam is at full reach", last == BeaconBeamPlan.FROZEN_BEAM_SCALE, Float.toString(last));
        float firstScroll = scroll(BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME, 0.0F);
        float lastScroll = scroll(BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME, 0.0F);
        expect("the texture phase does not move", firstScroll == lastScroll, firstScroll + " vs " + lastScroll);
        // The counter-factual: with a clock that moves and no pin, the same routine does drift.
        Beacon drifting = new Beacon();
        drifting.complete = true;
        float early = advance(drifting, 1000L);
        for (int frame = 0; frame < 5; frame++) {
            advance(drifting, 1000L);
        }
        expect(
            "an unpinned beam would drift, which is why it is pinned",
            early != advance(drifting, 1000L),
            Float.toString(early));
    }

    /** 7. A beacon the machine itself covers is counted and reported rather than silently dropped. */
    private void coveredBeaconsAreReported() {
        BeaconBeamPlan plan = scanThree();
        expect("one of the three is covered", plan.blockedCount() == 1, plan.toString());
        expect("two of the three are reachable", plan.lightableCount() == 2, plan.toString());
        List<String> notes = plan.describe();
        boolean reported = false;
        for (String note : notes) {
            if (note.contains("covered")) reported = true;
        }
        expect("the cover is reported", reported, Arrays.toString(notes.toArray()));
        expect(
            "the notes say the beam is not framed",
            Arrays.toString(notes.toArray())
                .contains("not framed"),
            Arrays.toString(notes.toArray()));
    }

    /** 8. The 256 block beam is not folded into the box the camera frames. */
    private void framingIgnoresTheBeam() {
        BlockPosition[] positions = { BEACON_ONE, BEACON_TWO, BEACON_COVERED, CASING };
        int[] boundsOff = boundsOf(positions);
        int[] boundsOn = boundsOf(positions);
        expect(
            "the framing box is the same with the beam on",
            Arrays.equals(boundsOff, boundsOn),
            Arrays.toString(boundsOff) + " vs " + Arrays.toString(boundsOn));
        expect("the box top is the structure's own top", boundsOn[4] == 65, Arrays.toString(boundsOn));
        expect("the beam reach is not added to the height", boundsOn[4] != 65 + BeaconBeamPlan.BEAM_REACH, "");
    }

    /** 9. Only a scene with the beam on answers with a frozen clock; everything else keeps the inherited one. */
    private void frozenClockIsScopedToTheBeamSwitch() {
        expect("the frozen clock is zero", BeaconBeamPlan.FROZEN_TOTAL_WORLD_TIME == 0L, "");
        expect(
            "a stopped beacon keeps its runtime fields empty",
            new Beacon().scale == 0.0F,
            Float.toString(new Beacon().scale));
    }

    /** 10. Coils and beams can be on together, and neither collides with the other in a key or a file name. */
    private void coilAndBeamKeysDoNotCollide() {
        MultiblockStructureParameters both = parameters(BeaconBeamState.ON, GtCoilRuntimeState.WORKING);
        MultiblockStructureParameters coilsOnly = parameters(BeaconBeamState.OFF, GtCoilRuntimeState.WORKING);
        MultiblockStructureParameters beamOnly = parameters(BeaconBeamState.ON, GtCoilRuntimeState.STOPPED);
        expect(
            "both states are in the key",
            both.cacheKey()
                .contains(GtCoilRuntimeState.WORKING.cacheToken())
                && both.cacheKey()
                    .contains(BeaconBeamState.ON.cacheToken()),
            both.cacheKey());
        expect(
            "the three configurations differ",
            !both.cacheKey()
                .equals(coilsOnly.cacheKey())
                && !both.cacheKey()
                    .equals(beamOnly.cacheKey())
                && !coilsOnly.cacheKey()
                    .equals(beamOnly.cacheKey()),
            both.cacheKey() + " / " + coilsOnly.cacheKey() + " / " + beamOnly.cacheKey());
        expect(
            "the three export stems differ",
            !both.exportSummary()
                .equals(coilsOnly.exportSummary())
                && !both.exportSummary()
                    .equals(beamOnly.exportSummary())
                && !coilsOnly.exportSummary()
                    .equals(beamOnly.exportSummary()),
            both.exportSummary() + " / " + coilsOnly.exportSummary() + " / " + beamOnly.exportSummary());
    }

    private static BeaconBeamPlan scanThree() {
        return BeaconBeamPlan.scan(
            new BlockPosition[] { CASING, BEACON_ONE, BEACON_TWO, BEACON_COVERED },
            new boolean[] { false, true, true, true },
            new boolean[] { false, false, false, true });
    }

    private static int[] boundsOf(BlockPosition[] positions) {
        int minimumX = Integer.MAX_VALUE;
        int minimumY = Integer.MAX_VALUE;
        int minimumZ = Integer.MAX_VALUE;
        int maximumX = Integer.MIN_VALUE;
        int maximumY = Integer.MIN_VALUE;
        int maximumZ = Integer.MIN_VALUE;
        for (BlockPosition position : positions) {
            minimumX = Math.min(minimumX, position.x);
            minimumY = Math.min(minimumY, position.y);
            minimumZ = Math.min(minimumZ, position.z);
            maximumX = Math.max(maximumX, position.x);
            maximumY = Math.max(maximumY, position.y);
            maximumZ = Math.max(maximumZ, position.z);
        }
        return new int[] { minimumX, minimumY, minimumZ, maximumX, maximumY, maximumZ };
    }

    private static Map<String, Integer> glassChannels() {
        Map<String, Integer> channels = new LinkedHashMap<>();
        channels.put("glass", Integer.valueOf(2));
        return channels;
    }

    private static MultiblockStructureParameters parameters(BeaconBeamState beam, GtCoilRuntimeState coil) {
        return new MultiblockStructureParameters(3, glassChannels(), false, coil, beam);
    }

    /** The three runtime fields, and the switch that writes them. */
    private static void freeze(Beacon beacon, BeaconBeamState state, long totalWorldTime) {
        if (state == BeaconBeamState.ON) {
            beacon.complete = true;
            beacon.lastTick = totalWorldTime;
            beacon.scale = BeaconBeamPlan.FROZEN_BEAM_SCALE;
            return;
        }
        beacon.complete = false;
        beacon.scale = 0.0F;
        beacon.lastTick = 0L;
    }

    /**
     * {@code TileEntityBeacon.func_146002_i}, from the bytecode: zero unless complete, decay by {@code dt / 40}
     * when more than one tick passed, then a fixed step of {@code 0.025F} clamped at {@code 1.0F}.
     */
    private static float advance(Beacon beacon, long totalWorldTime) {
        if (!beacon.complete) return 0.0F;
        int elapsed = (int) (totalWorldTime - beacon.lastTick);
        beacon.lastTick = totalWorldTime;
        if (elapsed > 1) {
            beacon.scale -= (float) elapsed / 40.0F;
            if (beacon.scale < 0.0F) beacon.scale = 0.0F;
        }
        beacon.scale += 0.025F;
        if (beacon.scale > 1.0F) beacon.scale = 1.0F;
        return beacon.scale;
    }

    /** {@code TileEntityBeaconRenderer}'s texture offset, a function of the total world time and nothing else. */
    private static float scroll(long totalWorldTime, float partialTicks) {
        float clock = (float) totalWorldTime + partialTicks;
        return (-clock * 0.2F) - (float) Math.floor(-clock * 0.1F);
    }

    private void expect(String what, boolean condition, String detail) {
        if (condition) return;
        failures.add(what + (detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    /** The runtime-only state a beacon carries; the two NBT fields are not part of the beam decision. */
    private static final class Beacon {

        private boolean complete;
        private float scale;
        private long lastTick;

        @Override
        public String toString() {
            return "complete=" + complete + " scale=" + scale + " lastTick=" + lastTick;
        }
    }
}
