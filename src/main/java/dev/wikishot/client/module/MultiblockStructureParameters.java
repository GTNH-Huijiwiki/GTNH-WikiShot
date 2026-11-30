package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * One complete, immutable set of structure inputs for a build.
 *
 * <p>
 * Everything that can change what a machine builds lives here, so nothing downstream has to remember to include
 * a newly added parameter. That matters for two things in particular that used to key on the variant alone: the
 * scene cache, which would otherwise serve a borosilicate structure for a quartz one, and the export file name,
 * which would otherwise let two coil tiers overwrite each other's PNG.
 * </p>
 *
 * <p>
 * The running-effect switch belongs here for the same reason and more sharply. A running machine is not the
 * stopped one with something drawn on top: the Forge of Gods loses its solid ring casings and the Nano Forge
 * swaps its whole tier 4 render assembly for air. Two builds at the same variant and the same channels but
 * different switch positions are genuinely different structures, so they must never share a cache entry or a
 * file name.
 * </p>
 */
final class MultiblockStructureParameters {

    /** Ordering is fixed so the cache key and the export summary are stable across sessions. */
    private final Map<String, Integer> channelTiers;
    final int triggerStackSize;
    /** Whether the machine's verified native running effect should be installed into the built structure. */
    final boolean runningEffect;
    /**
     * Whether the structure's recognised heating coils carry the metadata GregTech draws a running coil with.
     *
     * <p>
     * Separate from {@link #runningEffect} because it is a different thing: an effect installs a native renderer
     * and is registered per machine, while this is a property any coil-bearing structure has, discovered from the
     * blocks themselves. A machine may legitimately have one, both or neither.
     * </p>
     */
    final GtCoilRuntimeState coilRuntime;
    /**
     * Whether the structure's vanilla beacons are frozen in the state a working beacon is drawn with.
     *
     * <p>
     * A third kind of thing again. It changes no block and no metadata — a beacon is the same block either way —
     * but it does change the picture, and it is discovered from the blocks rather than registered per machine, so
     * it belongs here with the other two rather than in the effect that installs renderers.
     * </p>
     */
    final BeaconBeamState beaconBeam;
    /**
     * Which of a blade-bearing machine's rotor overlay states the structure is frozen in.
     *
     * <p>
     * A fourth kind of thing, and the one that reaches furthest outside this structure: it changes no block and no
     * metadata, and what it writes is not the machine's NBT but a client-side renderer table keyed by world. It
     * belongs here all the same, because the rule this class exists for is that anything that changes the picture
     * changes the cache key — the empty-shell picture and the running one are different pictures of the same
     * structure, and sharing a cache entry or a PNG between them would be a quiet, wrong export.
     * </p>
     *
     * <p>
     * Inert on a machine outside the rotor families: the state is carried, the scene is not decorated, and nothing
     * reads it.
     * </p>
     */
    final GtRotorState rotorState;
    /**
     * Whether the positions that take a hatch or a bus get one, as NEI's preview shows them, or the casing that
     * would stand there otherwise. Positions that only ever take a hatch, such as the muffler on top of an Electric
     * Blast Furnace, keep it either way.
     */
    final boolean hatches;
    /** Whether the controller itself is frozen in its active state, so it shows its running face. */
    final boolean controllerActive;

    MultiblockStructureParameters(int triggerStackSize, Map<String, Integer> channelTiers) {
        this(triggerStackSize, channelTiers, false);
    }

    MultiblockStructureParameters(int triggerStackSize, Map<String, Integer> channelTiers, boolean runningEffect) {
        this(triggerStackSize, channelTiers, runningEffect, GtCoilRuntimeState.DEFAULT);
    }

    MultiblockStructureParameters(int triggerStackSize, Map<String, Integer> channelTiers, boolean runningEffect,
        GtCoilRuntimeState coilRuntime) {
        this(triggerStackSize, channelTiers, runningEffect, coilRuntime, BeaconBeamState.DEFAULT);
    }

    MultiblockStructureParameters(int triggerStackSize, Map<String, Integer> channelTiers, boolean runningEffect,
        GtCoilRuntimeState coilRuntime, BeaconBeamState beaconBeam) {
        this(triggerStackSize, channelTiers, runningEffect, coilRuntime, beaconBeam, GtRotorState.DEFAULT);
    }

    MultiblockStructureParameters(int triggerStackSize, Map<String, Integer> channelTiers, boolean runningEffect,
        GtCoilRuntimeState coilRuntime, BeaconBeamState beaconBeam, GtRotorState rotorState) {
        this.runningEffect = runningEffect;
        this.coilRuntime = coilRuntime == null ? GtCoilRuntimeState.DEFAULT : coilRuntime;
        this.beaconBeam = beaconBeam == null ? BeaconBeamState.DEFAULT : beaconBeam;
        this.rotorState = rotorState == null ? GtRotorState.DEFAULT : rotorState;
        this.hatches = true;
        this.controllerActive = false;
        this.triggerStackSize = Math.max(1, triggerStackSize);
        Map<String, Integer> sorted = new TreeMap<>();
        if (channelTiers != null) {
            for (Map.Entry<String, Integer> entry : channelTiers.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                if (entry.getValue()
                    .intValue() <= 0) {
                    continue;
                }
                sorted.put(entry.getKey(), entry.getValue());
            }
        }
        this.channelTiers = Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
    }

    private MultiblockStructureParameters(MultiblockStructureParameters source, boolean hatches, boolean runningEffect,
        GtCoilRuntimeState coilRuntime, BeaconBeamState beaconBeam, GtRotorState rotorState, boolean controllerActive) {
        this.channelTiers = source.channelTiers;
        this.triggerStackSize = source.triggerStackSize;
        this.runningEffect = runningEffect;
        this.coilRuntime = coilRuntime;
        this.beaconBeam = beaconBeam;
        this.rotorState = rotorState;
        this.hatches = hatches;
        this.controllerActive = controllerActive;
    }

    MultiblockStructureParameters withHatches(boolean included) {
        return included == hatches ? this
            : new MultiblockStructureParameters(
                this,
                included,
                runningEffect,
                coilRuntime,
                beaconBeam,
                rotorState,
                controllerActive);
    }

    /**
     * The same structure with the machine working: active controller, lit coils and beacons, turning rotor, and its
     * native effect where there is one to install. A state the structure has nothing for changes nothing.
     */
    MultiblockStructureParameters running(boolean effectAvailable) {
        return new MultiblockStructureParameters(
            this,
            hatches,
            effectAvailable,
            GtCoilRuntimeState.WORKING,
            BeaconBeamState.ON,
            GtRotorState.SPINNING,
            true);
    }

    /** The same structure with the machine switched off, whatever the individual switches ask for. */
    MultiblockStructureParameters stopped(GtRotorState restingRotor) {
        return new MultiblockStructureParameters(
            this,
            hatches,
            false,
            GtCoilRuntimeState.STOPPED,
            BeaconBeamState.OFF,
            restingRotor,
            false);
    }

    /**
     * The parts of a file name that tell this structure from the machine's default one: the variant and the channels
     * that differ from it. Empty for the default structure.
     */
    String structureName(MultiblockStructureParameters defaults) {
        StringBuilder name = new StringBuilder();
        if (triggerStackSize != defaults.triggerStackSize) appendPart(name, "v" + triggerStackSize);
        for (Map.Entry<String, Integer> entry : channelTiers.entrySet()) {
            if (!entry.getValue()
                .equals(defaults.channelTiers.get(entry.getKey()))) {
                appendPart(name, entry.getKey() + entry.getValue());
            }
        }
        return name.toString();
    }

    /** The runtime switches that differ from the resting machine, as file name parts. */
    String runtimeName(MultiblockStructureParameters defaults) {
        StringBuilder name = new StringBuilder();
        if (runningEffect) appendPart(name, "fx");
        if (coilRuntime == GtCoilRuntimeState.WORKING) appendPart(name, "coil");
        if (beaconBeam == BeaconBeamState.ON) appendPart(name, "beacon");
        if (rotorState != defaults.rotorState) {
            appendPart(
                name,
                "rotor-" + rotorState.name()
                    .toLowerCase(java.util.Locale.ROOT));
        }
        return name.toString();
    }

    private static void appendPart(StringBuilder name, String part) {
        if (name.length() > 0) name.append('_');
        name.append(part);
    }

    static MultiblockStructureParameters defaults() {
        return new MultiblockStructureParameters(1, Collections.<String, Integer>emptyMap());
    }

    Map<String, Integer> channelTiers() {
        return channelTiers;
    }

    /** Identity of the structure these parameters produce; safe as a cache key. */
    String cacheKey() {
        StringBuilder key = new StringBuilder("v").append(triggerStackSize);
        for (Map.Entry<String, Integer> entry : channelTiers.entrySet()) {
            key.append('|')
                .append(entry.getKey())
                .append('=')
                .append(entry.getValue());
        }
        // Appended only when on, so every cache key and export name a stopped machine ever had stays what it was.
        if (runningEffect) key.append("|fx=on");
        // A running machine is a different structure: the coils are not the same blocks, and a stopped build and
        // a running build of the same machine must not share a cache entry or a PNG.
        String coil = coilRuntime.cacheToken();
        if (!coil.isEmpty()) key.append('|')
            .append(coil);
        // Same reasoning: a lit beacon is a different picture from an unlit one, and the two must not share a PNG.
        String beam = beaconBeam.cacheToken();
        if (!beam.isEmpty()) key.append('|')
            .append(beam);
        // And again: nine cells of rotor overlay cannot share a cache entry with nine cells of plain casing.
        String rotor = rotorState.cacheToken();
        if (!rotor.isEmpty()) key.append('|')
            .append(rotor);
        if (controllerActive) key.append("|active=on");
        if (!hatches) key.append("|hatches=off");
        return key.toString();
    }

    /**
     * A short, filename-safe summary for the export stem.
     *
     * <p>
     * Channel names are abbreviated to their first four characters, which keeps a stem readable while still
     * distinguishing the configurations a user is likely to export side by side. It is deliberately not a hash:
     * a person looking at a folder of PNGs should be able to tell which is which. The hatch switch is not part of it:
     * every machine has that switch, including those whose names carry no summary at all, so the module appends its
     * own suffix.
     * </p>
     */
    String exportSummary() {
        StringBuilder summary = new StringBuilder("v").append(triggerStackSize);
        for (Map.Entry<String, Integer> entry : channelTiers.entrySet()) {
            String name = entry.getKey();
            summary.append('-')
                .append(name.length() <= 4 ? name : name.substring(0, 4))
                .append(entry.getValue());
        }
        if (runningEffect) summary.append("-fx");
        summary.append(coilRuntime.exportToken());
        summary.append(beaconBeam.exportToken());
        summary.append(rotorState.exportToken());
        return summary.toString();
    }

    @Override
    public String toString() {
        return cacheKey();
    }
}
