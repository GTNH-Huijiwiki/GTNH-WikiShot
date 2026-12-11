package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.client.resources.I18n;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.client.gui.contract.SubjectParameters;

/**
 * Discovers, measures and holds the structure parameters of each multiblock subject.
 *
 * <p>
 * Two kinds of input exist, and both are found rather than assumed:
 * </p>
 *
 * <ul>
 * <li><b>The structure variant</b> — the trigger stack size, which every {@code IConstructable} receives and
 * which GregTech machines branch on directly (the PCB Factory's three layouts, the Nano Forge's tier).</li>
 * <li><b>StructureLib channels</b> — named tiers such as glass, coil or solenoid.</li>
 * </ul>
 *
 * <p>
 * Channels come from {@link ConstructableDataAccess} whenever the pack has BlockRenderer6343, because that table
 * is derived from the structure definitions themselves and is simply better than anything a preview can measure.
 * In particular it reports a channel's real maximum tier, so every tier {@code 1..max} is offered — including
 * ones whose structures happen to be block-for-block identical, which a fingerprint sweep would wrongly discard.
 * A borosilicate tier that only changes which glass is placed is still a tier the user wants to pick.
 * </p>
 *
 * <p>
 * Without that table the machine is asked instead: builds run with a trigger whose channel compound records every
 * name looked up, and that recording is the channel list. Tiers then have to be measured by fingerprint, which is
 * strictly weaker — it can only find tiers that change the structure — so it is a fallback, never the preference.
 * </p>
 *
 * <p>
 * The structure variant is a separate concept and is never inferred from channel data. It is the trigger stack
 * size, the machine decides what it means, and {@code getMaxTotalTier()} is a channel figure that says nothing
 * about it.
 * </p>
 *
 * <p>
 * Probing is linear, never a cartesian product: the variant sweep holds every channel at its default, and each
 * channel sweep holds the variant and the other channels at theirs. It runs once per subject, on the first
 * session open, and never during a catalog snapshot or a GUI frame.
 * </p>
 */
final class GtMultiblockParameterStore {

    static final String VARIANT_PARAMETER = "structure_variant";
    /**
     * The running-effect switch.
     *
     * <p>
     * Published only for the machines {@link MultiblockRunningEffectRegistry} knows a verified native effect for,
     * so an ordinary multiblock shows no switch at all rather than an inert one. It is an enumeration of 0 and 1
     * rather than a boolean purely so it travels through the same integer machinery as every other parameter
     * here; the GUI renders whatever the contract describes and knows nothing about what it means.
     * </p>
     */
    static final String EFFECT_PARAMETER = "running_effect";
    static final int EFFECT_OFF = 0;
    static final int EFFECT_ON = 1;
    /**
     * The running state of a structure that contains heating coils: stopped or working.
     *
     * <p>
     * Separate from the effect switch because it is a different thing with a different scope. An effect is a
     * native renderer registered for one controller; this is a property of the blocks any coil-bearing structure
     * happens to contain, discovered by scanning what the machine built. Publishing it on a machine with no coils
     * would be a control that does nothing, so it is offered only where the scan found some.
     * </p>
     */
    static final String COIL_RUNTIME_PARAMETER = "coil_runtime";
    static final String BEACON_BEAM_PARAMETER = "beacon_beam";
    static final int COIL_STOPPED = GtCoilRuntimeState.STOPPED.value;
    static final int COIL_WORKING = GtCoilRuntimeState.WORKING.value;

    static final int BEACON_OFF = BeaconBeamState.OFF.value;
    static final int BEACON_ON = BeaconBeamState.ON.value;
    /**
     * Which nine-cell rotor overlay state a blade-bearing multiblock is frozen in.
     *
     * <p>
     * Published only for the machines whose controller is in a rotor family, and with the values that family really
     * has: the large turbines three states, the industrial centrifuge two, the rotor hatch three again, and the row is
     * built from the capability rather than from a fixed set. Unlike the coil and beam rows it costs no probe — it is
     * decided from the controller class — so a machine outside these families simply has no row.
     * </p>
     */
    static final String ROTOR_STATE_PARAMETER = "rotor_state";

    private static final int[] COIL_VALUES = new int[] { COIL_STOPPED, COIL_WORKING };
    private static final int[] COIL_STOPPED_ONLY = new int[] { COIL_STOPPED };
    private static final int[] BEACON_VALUES = new int[] { BEACON_OFF, BEACON_ON };
    private static final int[] BEACON_OFF_ONLY = new int[] { BEACON_OFF };
    /** Channel parameters are namespaced so a channel can never collide with a built-in parameter id. */
    static final String CHANNEL_PREFIX = "channel.";
    /** Upper bound of a sweep. No GregTech controller is known to branch above this on a single input. */
    static final int MAX_PROBE_VALUE = 8;
    /** Fallback observation constructs each channel repeatedly, so its work must stay tightly bounded. */
    static final int MAX_OBSERVED_CHANNELS = 6;
    /** BR already did the scan; this is only a defensive compatibility ceiling, not a work budget. */
    static final int MAX_BR_CHANNELS = 64;
    static final int MAX_BR_TIER = 100;
    /** Total wall-clock budget for one subject's whole measurement sweep. */
    static final long MAX_MEASURE_MILLIS = 12_000L;

    private final Map<String, Measurement> measurements = new ConcurrentHashMap<>();
    /** Subject id to the id of its registered running effect. Absent means the machine has no native effect. */
    private final Map<String, String> effectIds = new ConcurrentHashMap<>();
    /** Subject id to why its effect cannot run here; absent means it can. */
    private final Map<String, String> effectUnavailable = new ConcurrentHashMap<>();
    /**
     * Subject id to whether its structure contains recognised heating coils.
     *
     * <p>
     * Absent means "not asked yet": a probe that failed to build the machine is not proof that it has no coils, so
     * it is not remembered. {@code FALSE} is a real answer and says the machine has none — it is stored so the
     * structure is not built a second time, and it must never be read as "worth a control". Anything that decides
     * what the user sees has to compare against {@code Boolean.TRUE}; only "have we already asked" may use
     * {@code containsKey}.
     * </p>
     */
    private final Map<String, Boolean> coilSupported = new ConcurrentHashMap<>();
    /** Subject id to why coils cannot be recognised at all on this client; absent means they can. */
    private final Map<String, String> coilUnavailable = new ConcurrentHashMap<>();
    /**
     * Subject id to whether its structure contains vanilla beacons, with the same discipline as
     * {@link #coilSupported}: {@code FALSE} is a real answer, so only "have we asked" may use {@code containsKey}.
     */
    private final Map<String, Boolean> beaconSupported = new ConcurrentHashMap<>();
    /** Subject id to how many of its beacons the structure itself covers; absent means none were found. */
    private final Map<String, Integer> beaconCovered = new ConcurrentHashMap<>();
    /** Subject id to why beams cannot be switched on this client; absent means they can. */
    private final Map<String, String> beaconUnavailable = new ConcurrentHashMap<>();
    /**
     * Subject id to the rotor family its controller belongs to; absent means it belongs to none.
     *
     * <p>
     * Presence is a positive fact rather than "we have asked", so unlike {@link #coilSupported} this map may be read
     * with {@code containsKey}. The answer comes from the controller class, so there is no structure to build, no
     * probe that can fail, and nothing that would have to be retried on a later open.
     * </p>
     */
    private final Map<String, GtRotorOverlayCapability> rotorCapabilities = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Integer>> values = new ConcurrentHashMap<>();
    private final Map<String, Long> contentRevisions = new ConcurrentHashMap<>();
    private final AtomicLong revisionSource = new AtomicLong();
    private final AtomicLong parameterRevision = new AtomicLong();

    /** What one subject's sweep proved. Immutable once stored. */
    private static final class Measurement {

        private final int[] variants;
        private final Map<String, int[]> channels;
        private final Map<String, Map<Integer, String>> channelTierLabels;
        /** True once NEI's item list was ready when the optional tier labels were resolved. */
        private final boolean channelTierLabelsReady;
        /** Where the channel list came from, for the log and for deciding whether to re-ask. */
        private final String channelSource;
        /**
         * True once BlockRenderer6343 supplied the channels.
         *
         * <p>
         * While false the measurement is provisional: BlockRenderer6343 populates its table from a background
         * thread, so a machine that had no data on the first open can have full data on the next one. Caching
         * the first negative answer forever would permanently strand such a machine on the weaker fallback.
         * </p>
         */
        private final boolean fromConstructableData;

        private Measurement(int[] variants, Map<String, int[]> channels,
            Map<String, Map<Integer, String>> channelTierLabels, boolean channelTierLabelsReady, String channelSource,
            boolean fromConstructableData) {
            this.variants = variants;
            this.channels = Collections.unmodifiableMap(new LinkedHashMap<>(channels));
            this.channelTierLabels = Collections.unmodifiableMap(new LinkedHashMap<>(channelTierLabels));
            this.channelTierLabelsReady = channelTierLabelsReady;
            this.channelSource = channelSource;
            this.fromConstructableData = fromConstructableData;
        }

        private boolean adjustable() {
            return variants.length > 1 || !channels.isEmpty();
        }
    }

    /** Snapshot for the GUI. Cheap by construction: it only reads what a previous open already measured. */
    SubjectParameters parameters(String subjectId) {
        Measurement measurement = measurements.get(subjectId);
        if (measurement == null || !adjustable(subjectId, measurement)) return SubjectParameters.empty(subjectId);
        List<SubjectParameter> definitions = new ArrayList<>();
        Map<String, String> current = new LinkedHashMap<>();
        Map<String, Integer> chosen = chosenValues(subjectId, measurement);
        // First, because it is the one control that changes what the picture is of rather than how it is built.
        if (effectIds.containsKey(subjectId)) {
            String unavailable = effectUnavailable.get(subjectId);
            if (unavailable == null) {
                definitions.add(
                    effectSwitch(
                        localized("gui.wikishot.multiblock.parameter.running_effect.tooltip", effectIds.get(subjectId)),
                        true));
            } else {
                // The machine has a native effect this client cannot produce. Saying so is better than hiding it:
                // an absent switch looks like a machine that never had a running visual.
                definitions.add(
                    effectSwitch(
                        localized(
                            "gui.wikishot.multiblock.parameter.running_effect.unavailable",
                            effectIds.get(subjectId),
                            unavailable),
                        false));
            }
            current.put(
                EFFECT_PARAMETER,
                Integer.toString(
                    chosen.get(EFFECT_PARAMETER)
                        .intValue()));
        }
        if (coilRowVisible(subjectId)) {
            // The row is here because the machine has coils; it stops being switchable when there is a reason to
            // explain instead, such as the coil interface disappearing after the structure was probed.
            String unavailable = coilUnavailable.get(subjectId);
            boolean switchable = unavailable == null;
            definitions.add(coilSwitch(switchable ? coilTooltip() : coilUnavailableTooltip(unavailable), switchable));
            current.put(
                COIL_RUNTIME_PARAMETER,
                Integer.toString(
                    chosen.get(COIL_RUNTIME_PARAMETER)
                        .intValue()));
        }
        if (beaconRowVisible(subjectId)) {
            String unavailable = beaconUnavailable.get(subjectId);
            boolean switchable = unavailable == null;
            definitions.add(
                beaconSwitch(
                    switchable ? beaconTooltip(beaconCovered(subjectId)) : beaconUnavailableTooltip(unavailable),
                    switchable));
            current.put(
                BEACON_BEAM_PARAMETER,
                Integer.toString(
                    chosen.get(BEACON_BEAM_PARAMETER)
                        .intValue()));
        }
        GtRotorOverlayCapability rotor = rotorCapabilities.get(subjectId);
        if (rotor != null) {
            // The row is here because the controller is in a rotor family, and it offers exactly the states that
            // family has. It stops being switchable when the GregTech entry points themselves are missing, which is
            // worth saying outright rather than hiding: an absent row would look like a machine without blades.
            String unavailable = rotorUnavailable(subjectId);
            boolean switchable = unavailable.isEmpty();
            definitions.add(
                rotorSwitch(
                    switchable ? rotorTooltip(rotor) : rotorUnavailableTooltip(unavailable),
                    rotor,
                    switchable));
            current.put(
                ROTOR_STATE_PARAMETER,
                Integer.toString(
                    chosen.get(ROTOR_STATE_PARAMETER)
                        .intValue()));
        }
        if (measurement.variants.length > 1) {
            definitions.add(
                enumeration(
                    VARIANT_PARAMETER,
                    localized("gui.wikishot.multiblock.parameter.variant"),
                    localized(
                        "gui.wikishot.multiblock.parameter.variant.tooltip",
                        Integer.valueOf(measurement.variants.length)),
                    measurement.variants));
            current.put(
                VARIANT_PARAMETER,
                Integer.toString(
                    chosen.get(VARIANT_PARAMETER)
                        .intValue()));
        }
        for (Map.Entry<String, int[]> channel : measurement.channels.entrySet()) {
            String id = CHANNEL_PREFIX + channel.getKey();
            definitions.add(
                enumeration(
                    id,
                    channelDisplayName(channel.getKey()),
                    localized(
                        "gui.wikishot.multiblock.parameter.channel.tooltip",
                        channel.getKey(),
                        Integer.valueOf(channel.getValue().length)),
                    channel.getValue(),
                    measurement.channelTierLabels.get(channel.getKey())));
            current.put(
                id,
                Integer.toString(
                    chosen.get(id)
                        .intValue()));
        }
        return new SubjectParameters(subjectId, parameterRevision.get(), definitions, current);
    }

    /** Changes whenever any subject's parameters do. */
    long revision() {
        return parameterRevision.get();
    }

    /** For a parameter the module keeps itself: advances the same revisions a stored value would. */
    void touch(String subjectId) {
        invalidate(subjectId);
    }

    /** The parameter snapshot a build should use; always legal for whatever has been measured. */
    MultiblockStructureParameters structureParameters(String subjectId) {
        return structureParameters(subjectId, null);
    }

    /**
     * The lowest channel tier a machine can work with, where its structure accepts lower ones that no recipe can use.
     * That tier becomes the machine's default. The Dimensionally Transcendent Plasma Forge starts at awakened draconium
     * coils, the eleventh coil tier.
     */
    private static final Map<String, Map<String, Integer>> LOWEST_USABLE_TIERS = Collections
        .singletonMap("multimachine.plasmaforge", Collections.singletonMap("coil", 11));

    private static Map<String, int[]> usableTiers(String subjectId, Map<String, int[]> channels) {
        Map<String, Integer> floors = LOWEST_USABLE_TIERS.get(subjectId);
        if (floors == null) return channels;
        Map<String, int[]> usable = new LinkedHashMap<>(channels);
        for (Map.Entry<String, Integer> floor : floors.entrySet()) {
            int[] tiers = usable.get(floor.getKey());
            if (tiers == null) continue;
            int[] kept = java.util.Arrays.stream(tiers)
                .filter(tier -> tier >= floor.getValue())
                .toArray();
            if (kept.length > 0) usable.put(floor.getKey(), kept);
        }
        return usable;
    }

    /** The structure a machine builds when nothing was chosen, which is what a file name is compared against. */
    MultiblockStructureParameters defaultParameters(String subjectId) {
        // A non-empty override map means "ignore the stored values"; this key matches no parameter.
        return structureParameters(subjectId, Collections.singletonMap("defaults", ""));
    }

    /** Whether the machine's native running effect can be installed into a structure of this variant. */
    boolean effectSupports(GtMultiblockEntry entry, int triggerStackSize) {
        MultiblockRunningEffect effect = MultiblockRunningEffectRegistry.find(entry);
        return effect != null && effect.unavailableReason() == null && effect.supports(triggerStackSize);
    }

    /**
     * Resolves a parameter snapshot using explicit string overrides when supplied (for queued exports), falling back
     * to the store's live values when {@code overrides} is null or empty. Never mutates stored values.
     */
    MultiblockStructureParameters structureParameters(String subjectId, Map<String, String> overrides) {
        Measurement measurement = measurements.get(subjectId);
        if (measurement == null) return MultiblockStructureParameters.defaults();
        Map<String, Integer> chosen = chosenValues(subjectId, measurement, overrides);
        Map<String, Integer> channelTiers = new LinkedHashMap<>();
        for (String channel : measurement.channels.keySet()) {
            channelTiers.put(channel, chosen.get(CHANNEL_PREFIX + channel));
        }
        return new MultiblockStructureParameters(
            chosen.get(VARIANT_PARAMETER)
                .intValue(),
            channelTiers,
            chosen.get(EFFECT_PARAMETER)
                .intValue() == EFFECT_ON,
            GtCoilRuntimeState.fromValue(
                chosen.get(COIL_RUNTIME_PARAMETER)
                    .intValue()),
            BeaconBeamState.fromValue(
                chosen.get(BEACON_BEAM_PARAMETER)
                    .intValue()),
            GtRotorState.fromValue(
                chosen.get(ROTOR_STATE_PARAMETER)
                    .intValue()));
    }

    /**
     * Resolves every parameter to a legal value.
     *
     * <p>
     * A stored value that is no longer legal — because a sweep was redone, or a pack update changed the machine —
     * falls back to the first measured candidate rather than being carried forward. That keeps a stale preference
     * from silently asking for a structure the machine cannot build.
     * </p>
     */
    private Map<String, Integer> chosenValues(String subjectId, Measurement measurement) {
        return chosenValues(subjectId, measurement, null);
    }

    private Map<String, Integer> chosenValues(String subjectId, Measurement measurement,
        Map<String, String> overrides) {
        Map<String, Integer> stored;
        if (overrides != null && !overrides.isEmpty()) {
            stored = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : overrides.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                try {
                    stored.put(
                        entry.getKey(),
                        Integer.valueOf(
                            Integer.parseInt(
                                entry.getValue()
                                    .trim())));
                } catch (NumberFormatException ignored) {}
            }
        } else {
            stored = values.get(subjectId);
        }
        Map<String, Integer> resolved = new LinkedHashMap<>();
        resolved.put(EFFECT_PARAMETER, Integer.valueOf(pick(stored, EFFECT_PARAMETER, effectValues(subjectId))));
        resolved
            .put(COIL_RUNTIME_PARAMETER, Integer.valueOf(pick(stored, COIL_RUNTIME_PARAMETER, coilValues(subjectId))));
        resolved
            .put(BEACON_BEAM_PARAMETER, Integer.valueOf(pick(stored, BEACON_BEAM_PARAMETER, beaconValues(subjectId))));
        resolved
            .put(ROTOR_STATE_PARAMETER, Integer.valueOf(pick(stored, ROTOR_STATE_PARAMETER, rotorValues(subjectId))));

        resolved.put(VARIANT_PARAMETER, Integer.valueOf(pick(stored, VARIANT_PARAMETER, measurement.variants)));
        for (Map.Entry<String, int[]> channel : measurement.channels.entrySet()) {
            String id = CHANNEL_PREFIX + channel.getKey();
            resolved.put(id, Integer.valueOf(pick(stored, id, channel.getValue())));
        }
        return resolved;
    }

    private static int pick(Map<String, Integer> stored, String parameterId, int[] legal) {
        int fallback = legal.length == 0 ? 1 : legal[0];
        if (stored == null) return fallback;
        Integer value = stored.get(parameterId);
        if (value == null) return fallback;
        for (int candidate : legal) {
            if (candidate == value.intValue()) return candidate;
        }
        return fallback;
    }

    /** Bumped whenever a subject's parameters change, so the GUI closes and reopens its session. */
    long contentRevision(String subjectId) {
        Long revision = contentRevisions.get(subjectId);
        return revision == null ? 0L : revision.longValue();
    }

    boolean apply(String subjectId, String parameterId, String value) {
        Measurement measurement = measurements.get(subjectId);
        if (measurement == null) return false;
        int[] legal = legalValues(subjectId, measurement, parameterId);
        if (legal == null) return false;
        int requested;
        try {
            requested = Integer.parseInt(value.trim());
        } catch (NumberFormatException notANumber) {
            return false;
        }
        for (int candidate : legal) {
            if (candidate != requested) continue;
            Map<String, Integer> stored = new LinkedHashMap<>();
            Map<String, Integer> previous = values.get(subjectId);
            if (previous != null) stored.putAll(previous);
            stored.put(parameterId, Integer.valueOf(requested));
            values.put(subjectId, Collections.unmodifiableMap(stored));
            invalidate(subjectId);
            return true;
        }
        return false;
    }

    private int[] legalValues(String subjectId, Measurement measurement, String parameterId) {
        if (EFFECT_PARAMETER.equals(parameterId)) {
            if (!effectIds.containsKey(subjectId) || effectUnavailable.containsKey(subjectId)) return null;
            return new int[] { EFFECT_OFF, EFFECT_ON };
        }
        if (COIL_RUNTIME_PARAMETER.equals(parameterId)) {
            return coilSwitchable(subjectId) ? COIL_VALUES : null;
        }
        if (BEACON_BEAM_PARAMETER.equals(parameterId)) {
            return beaconSwitchable(subjectId) ? BEACON_VALUES : null;
        }
        if (ROTOR_STATE_PARAMETER.equals(parameterId)) {
            // Same gating as the coil and beam rows: a machine outside a rotor family has no legal rotor value to
            // set, and neither has one whose GregTech entry points are missing — the row is there to say so, not to
            // accept a value it cannot honour.
            return rotorSwitchable(subjectId) ? rotorValues(subjectId) : null;
        }
        if (VARIANT_PARAMETER.equals(parameterId)) {
            return measurement.variants.length > 1 ? measurement.variants : null;
        }
        if (!parameterId.startsWith(CHANNEL_PREFIX)) return null;
        return measurement.channels.get(parameterId.substring(CHANNEL_PREFIX.length()));
    }

    boolean reset(String subjectId) {
        if (values.remove(subjectId) == null) return false;
        invalidate(subjectId);
        return true;
    }

    boolean hasParameters(String subjectId) {
        Measurement measurement = measurements.get(subjectId);
        return measurement != null && adjustable(subjectId, measurement);
    }

    /**
     * Whether the subject has anything worth showing a panel for.
     *
     * <p>
     * A machine with a running effect always does, even when its structure has exactly one variant and no
     * channels: the switch is the whole reason that panel exists there. A machine with neither still shows
     * nothing, which is what keeps an empty parameter area off every ordinary multiblock.
     * </p>
     */
    private boolean adjustable(String subjectId, Measurement measurement) {
        return measurement.adjustable() || effectIds.containsKey(subjectId)
            || coilRowVisible(subjectId)
            || beaconRowVisible(subjectId)
            || rotorRowVisible(subjectId);
    }

    /** Legal values of the coil running state: only "stopped" when there is nothing to switch. */
    private int[] coilValues(String subjectId) {
        return coilSwitchable(subjectId) ? COIL_VALUES : COIL_STOPPED_ONLY;
    }

    /**
     * Whether the running-state row belongs on this machine.
     *
     * <p>
     * The mapped value has to be {@code TRUE}, not merely present. Every structure without coils stores
     * {@code FALSE} so it is not built again, and reading that as presence would give every ordinary multiblock a
     * control it can never use. What survives here is a machine that genuinely has coils — including one whose
     * coils turned out to be unusable later, which still owes the user an explanation.
     * </p>
     */
    private boolean coilRowVisible(String subjectId) {
        return Boolean.TRUE.equals(coilSupported.get(subjectId));
    }

    private boolean coilSwitchable(String subjectId) {
        return Boolean.TRUE.equals(coilSupported.get(subjectId)) && !coilUnavailable.containsKey(subjectId);
    }

    /** Legal values of the beam switch: only "off" when there is no beacon to switch. */
    private int[] beaconValues(String subjectId) {
        return beaconSwitchable(subjectId) ? BEACON_VALUES : BEACON_OFF_ONLY;
    }

    /** How many of this machine's beacons the structure covers, for the tooltip. */
    private int beaconCovered(String subjectId) {
        Integer covered = beaconCovered.get(subjectId);
        return covered == null ? 0 : covered.intValue();
    }

    private boolean beaconSwitchable(String subjectId) {
        return Boolean.TRUE.equals(beaconSupported.get(subjectId)) && !beaconUnavailable.containsKey(subjectId);
    }

    /**
     * Whether the beam row belongs on this machine.
     *
     * <p>
     * {@code TRUE} only, for the reason spelled out on {@link #coilSupported}: a machine with no beacons stores
     * {@code FALSE} so it is not built twice, and reading that as presence would give every multiblock in the pack
     * a switch that can never move.
     * </p>
     */
    private boolean beaconRowVisible(String subjectId) {
        return Boolean.TRUE.equals(beaconSupported.get(subjectId));
    }

    /** {@code {0}} when the effect is missing or unusable, {@code {0, 1}} when it can actually be switched on. */
    private int[] effectValues(String subjectId) {
        if (!effectIds.containsKey(subjectId) || effectUnavailable.containsKey(subjectId)) {
            return new int[] { EFFECT_OFF };
        }
        return new int[] { EFFECT_OFF, EFFECT_ON };
    }

    /**
     * The running-effect row.
     *
     * <p>
     * Built here rather than through {@link #enumeration} because a switch reads badly with its raw value in
     * front of it: a tier wants to say "5 - Borosilicate", a switch just wants to say "On". The values behind
     * the labels are still the same integers every other parameter uses, so nothing downstream has to special
     * case it.
     * </p>
     *
     * @param switchable false when the effect exists but cannot run here, which leaves the row visible, explained
     *                   in its tooltip, and stuck on "off"
     */
    private static SubjectParameter effectSwitch(String tooltip, boolean switchable) {
        List<SubjectParameterOption> options = new ArrayList<>();
        options.add(
            new SubjectParameterOption(
                Integer.toString(EFFECT_OFF),
                localized("gui.wikishot.multiblock.parameter.running_effect.off")));
        if (switchable) {
            options.add(
                new SubjectParameterOption(
                    Integer.toString(EFFECT_ON),
                    localized("gui.wikishot.multiblock.parameter.running_effect.on")));
        }
        return SubjectParameter.enumeration(
            EFFECT_PARAMETER,
            localized("gui.wikishot.multiblock.parameter.running_effect"),
            tooltip,
            options,
            Integer.toString(EFFECT_OFF));
    }

    /**
     * Records whether this machine has a native running effect, and whether this client can produce it.
     *
     * <p>
     * Re-evaluated on every {@code ensureMeasured}, including the cheap upgrade path, because availability
     * depends on classes and fields that resolve lazily on first use: an effect can legitimately answer "not
     * yet" before anything has touched the mod that owns it.
     * </p>
     */
    private void refreshEffect(GtMultiblockEntry entry) {
        MultiblockRunningEffect effect = MultiblockRunningEffectRegistry.find(entry);
        if (effect == null) {
            effectIds.remove(entry.subjectId);
            effectUnavailable.remove(entry.subjectId);
            return;
        }
        effectIds.put(entry.subjectId, effect.id());
        String unavailable = effect.unavailableReason();
        String previous = effectUnavailable.get(entry.subjectId);
        if (unavailable == null) {
            if (previous != null) {
                effectUnavailable.remove(entry.subjectId);
                invalidate(entry.subjectId);
            }
            return;
        }
        if (!unavailable.equals(previous)) {
            effectUnavailable.put(entry.subjectId, unavailable);
            WikiShot.LOG.info(
                "GT multiblock running effect unavailable: module={}, subject={}, effect={}, reason={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                effect.id(),
                unavailable);
        }
    }

    /**
     * Decides whether this machine's structure contains coils worth switching, by asking the structure itself.
     *
     * <p>
     * The probe is one ordinary build at the machine's current defaults, and it is remembered once it has an
     * answer — true or false. A build that failed is not an answer, so it is left unremembered and tried again on
     * the next open rather than being cached as "no coils", which would strand the machine permanently.
     * </p>
     *
     * <p>
     * The default variant is what gets asked. A structure only reachable at another variant would be missed, which
     * is a deliberate limit: probing every variant would multiply the cost of opening a large machine, and a
     * missing running-state control is a smaller failure than a slow one.
     * </p>
     */
    private void refreshCoil(World source, GtMultiblockEntry entry) {
        String unavailable = GtHeatingCoilAdapter.unavailableReason();
        if (!unavailable.isEmpty()) {
            coilUnavailable.put(entry.subjectId, unavailable);
            return;
        }
        // Presence, deliberately: this is "have we already asked", and "no coils" is an answer worth keeping.
        if (coilSupported.containsKey(entry.subjectId)) return;
        GtHeatingCoilPlan plan = MultiblockConstructionDriver
            .probeCoils(source, entry, structureParameters(entry.subjectId));
        if (plan == null) return;
        coilSupported.put(entry.subjectId, Boolean.valueOf(plan.supported()));
        parameterRevision.incrementAndGet();
        WikiShot.LOG.info(
            "GT multiblock coil running state probed: module={}, subject={}, supported={}, slots={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            Boolean.valueOf(plan.supported()),
            Integer.valueOf(plan.size()));
    }

    /**
     * Asks one built structure whether it contains beacons, and how many of them the structure covers.
     *
     * <p>
     * A build that failed is not an answer, exactly as for coils: it is retried next time rather than remembered
     * as "this machine has no beacons".
     * </p>
     */
    private void refreshBeacon(World source, GtMultiblockEntry entry) {
        String unavailable = BeaconBeamAdapter.unavailableReason();
        if (!unavailable.isEmpty()) {
            beaconUnavailable.put(entry.subjectId, unavailable);
            return;
        }
        // Presence, deliberately: "have we already asked", and "no beacons" is an answer worth keeping.
        if (beaconSupported.containsKey(entry.subjectId)) return;
        BeaconBeamPlan plan = MultiblockConstructionDriver
            .probeBeacons(source, entry, structureParameters(entry.subjectId));
        if (plan == null) return;
        beaconSupported.put(entry.subjectId, Boolean.valueOf(plan.supported()));
        if (plan.supported()) beaconCovered.put(entry.subjectId, Integer.valueOf(plan.blockedCount()));
        parameterRevision.incrementAndGet();
        WikiShot.LOG.info(
            "GT multiblock beacon beam probed: module={}, subject={}, supported={}, count={}, covered={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            Boolean.valueOf(plan.supported()),
            Integer.valueOf(plan.size()),
            Integer.valueOf(plan.blockedCount()));
    }

    /** The beam row, in the same shape as every other enumeration the GUI renders. */
    private static SubjectParameter beaconSwitch(String tooltip, boolean switchable) {
        List<SubjectParameterOption> options = new ArrayList<>();
        options.add(
            new SubjectParameterOption(
                Integer.toString(BEACON_OFF),
                localized("gui.wikishot.multiblock.parameter.beacon_beam.off")));
        if (switchable) {
            options.add(
                new SubjectParameterOption(
                    Integer.toString(BEACON_ON),
                    localized("gui.wikishot.multiblock.parameter.beacon_beam.on")));
        }
        return SubjectParameter.enumeration(
            BEACON_BEAM_PARAMETER,
            localized("gui.wikishot.multiblock.parameter.beacon_beam"),
            tooltip,
            options,
            Integer.toString(BEACON_OFF));
    }

    /** Says what will actually be shown, including the case where the structure itself hides the beam. */
    private static String beaconTooltip(int covered) {
        if (covered > 0) {
            return localized("gui.wikishot.multiblock.parameter.beacon_beam.tooltip.covered", Integer.valueOf(covered));
        }
        return localized(
            "gui.wikishot.multiblock.parameter.beacon_beam.tooltip",
            Integer.valueOf(BeaconBeamPlan.BEAM_REACH));
    }

    private static String beaconUnavailableTooltip(String reason) {
        return localized("gui.wikishot.multiblock.parameter.beacon_beam.unavailable", String.valueOf(reason));
    }

    /** The coil running-state row, in the same shape as every other enumeration the GUI renders. */
    private static SubjectParameter coilSwitch(String tooltip, boolean switchable) {
        List<SubjectParameterOption> options = new ArrayList<>();
        options.add(
            new SubjectParameterOption(
                Integer.toString(COIL_STOPPED),
                localized("gui.wikishot.multiblock.parameter.coil_runtime.stopped")));
        if (switchable) {
            options.add(
                new SubjectParameterOption(
                    Integer.toString(COIL_WORKING),
                    localized("gui.wikishot.multiblock.parameter.coil_runtime.working")));
        }
        return SubjectParameter.enumeration(
            COIL_RUNTIME_PARAMETER,
            localized("gui.wikishot.multiblock.parameter.coil_runtime"),
            tooltip,
            options,
            Integer.toString(COIL_STOPPED));
    }

    private static String coilTooltip() {
        return localized(
            "gui.wikishot.multiblock.parameter.coil_runtime.tooltip",
            Integer.valueOf(GtHeatingCoilPlan.ACTIVE_METADATA_OFFSET));
    }

    private static String coilUnavailableTooltip(String reason) {
        return localized("gui.wikishot.multiblock.parameter.coil_runtime.unavailable", String.valueOf(reason));
    }

    private void invalidate(String subjectId) {
        contentRevisions.put(subjectId, Long.valueOf(revisionSource.incrementAndGet()));
        parameterRevision.incrementAndGet();
    }

    /**
     * Establishes a subject's adjustable inputs, and upgrades them later if better data arrives.
     *
     * <p>
     * Runs on the render thread during a session open, which is the only moment the module is allowed to build
     * anything. The expensive part — the variant sweep and, in the fallback, the per-channel sweeps — happens
     * once. The cheap part, asking BlockRenderer6343 for its table, is repeated on every open until it answers,
     * because that answer arrives on a background thread and may simply not have existed the first time.
     * </p>
     *
     * <p>
     * Every probe is bounded by the driver's own budgets and the whole sweep by {@link #MAX_MEASURE_MILLIS}; a
     * sweep that runs out of time keeps whatever it already proved, so a very large machine degrades to fewer
     * offered options rather than to a hang.
     * </p>
     */
    void ensureMeasured(World source, GtMultiblockEntry entry) {
        refreshEffect(entry);
        Measurement existing = measurements.get(entry.subjectId);
        if (existing != null && existing.fromConstructableData && existing.channelTierLabelsReady) {
            refreshRuntimeBlockParameters(source, entry);
            return;
        }
        if (existing != null) {
            upgradeFromConstructableData(entry, existing);
            refreshRuntimeBlockParameters(source, entry);
            return;
        }

        long started = System.nanoTime();
        long deadline = started + MAX_MEASURE_MILLIS * 1_000_000L;
        int[] variants = sweep(source, entry, deadline, new SweepAxis() {

            @Override
            public MultiblockStructureParameters at(int candidate) {
                return new MultiblockStructureParameters(candidate, Collections.<String, Integer>emptyMap());
            }
        });

        if (variants.length == 1) {
            // Some machines read the stack size only in construct. If survival gave one picture for every size but
            // construct gives several, the size variants are real and construct is the protocol that shows them.
            MultiblockConstructionDriver.setConstructOnly(entry.subjectId, true);
            int[] viaConstruct = sweep(source, entry, deadline, new SweepAxis() {

                @Override
                public MultiblockStructureParameters at(int candidate) {
                    return new MultiblockStructureParameters(candidate, Collections.<String, Integer>emptyMap());
                }
            }, CONSTRUCT_PROBE_LIMIT);
            if (viaConstruct.length > 1) variants = viaConstruct;
            else MultiblockConstructionDriver.setConstructOnly(entry.subjectId, false);
        }

        ChannelMeasurement blockRendererChannels = channelsFromConstructableData(entry);
        Map<String, int[]> channels = blockRendererChannels == null ? null : blockRendererChannels.tiers;
        Map<String, Map<Integer, String>> channelTierLabels = blockRendererChannels == null
            ? Collections.<String, Map<Integer, String>>emptyMap()
            : blockRendererChannels.labels;
        boolean channelTierLabelsReady = blockRendererChannels != null && blockRendererChannels.labelsReady;
        String channelSource = channels == null ? "observed" : "blockrenderer";
        boolean fromConstructableData = channels != null;
        Set<String> observed = Collections.emptySet();
        int skippedChannels = 0;
        if (channels == null) {
            observed = observeChannelsAcrossVariants(source, entry, variants, deadline);
            channels = new LinkedHashMap<>();
            for (String channel : observed) {
                if (channels.size() >= MAX_OBSERVED_CHANNELS || System.nanoTime() >= deadline) {
                    skippedChannels++;
                    continue;
                }
                int[] tiers = measureChannelTiers(source, entry, variants, channel, deadline);
                // Without BlockRenderer6343 a channel can only be recognised by the structures it changes.
                if (tiers.length > 1) channels.put(channel, tiers);
            }
        }

        measurements.put(
            entry.subjectId,
            new Measurement(
                variants,
                usableTiers(entry.subjectId, channels),
                channelTierLabels,
                channelTierLabelsReady,
                channelSource,
                fromConstructableData));
        parameterRevision.incrementAndGet();
        WikiShot.LOG.info(
            "GT multiblock parameters established: module={}, subject={}, variants={}, channelSource={}, "
                + "observedChannels={}, channels={}, skippedChannels={}, detail={}, measureMs={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            Arrays.toString(variants),
            channelSource,
            observed,
            Integer.valueOf(channels.size()),
            Integer.valueOf(skippedChannels),
            describe(channels),
            Long.valueOf((System.nanoTime() - started) / 1_000_000L));
        // Runtime block capabilities must be probed only after the structure inputs above are known. Before this
        // point structureParameters(subjectId) can return only the generic v1/no-channel fallback. That is not
        // necessarily the machine's measured default: Industrial Magic Matrix is a concrete counterexample —
        // the fallback probe found zero beacons while the immediately following measured build contained six,
        // and the false answer was then cached for the rest of the client session.
        refreshRuntimeBlockParameters(source, entry);
    }

    /**
     * Probes properties of the structure that depend on the final measured variant and channel defaults.
     *
     * <p>
     * Kept after measurement rather than at the top of {@link #ensureMeasured}: both probes build a real
     * structure from {@link #structureParameters(String)}, and asking them before a {@link Measurement} exists
     * silently substitutes {@code v1} with no named channels. A negative result is deliberately cached, so doing
     * that once would permanently hide a valid control until the game restarted.
     * </p>
     */
    private void refreshRuntimeBlockParameters(World source, GtMultiblockEntry entry) {
        refreshCoil(source, entry);
        refreshBeacon(source, entry);
        // Never needs the world it is passed: unlike the two above, this one asks the controller's class, not a
        // built structure, so there is nothing to build and nothing that can fail.
        refreshRotor(entry);
    }

    /**
     * Records which rotor family this machine's controller belongs to, if any, and which block will draw it.
     *
     * <p>
     * Unlike the coil and beacon rows this asks no structure. The controller class is read straight from the live
     * registry entry, so the answer is available on the first open, costs no build, and cannot be wrong because a
     * probe happened to fail.
     * </p>
     *
     * <p>
     * The class that answers and the class that draws are not always the same one: a machine taking a rotor hatch is
     * recognised by its controller but drawn by the hatch. Both are logged, because "the row is here but a different
     * block does the drawing" is precisely the thing worth being able to see afterwards.
     * </p>
     *
     * <p>
     * An unanswerable question must not erase a known answer: when the registry entry cannot be re-read the
     * previous answer is left alone rather than being replaced by "this machine has no rotor".
     * </p>
     */
    private void refreshRotor(GtMultiblockEntry entry) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return;
        Object prototype = entry.prototype(access);
        if (prototype == null) return;
        GtRotorOverlayCapability capability = GtRotorOverlayCapability.of(prototype.getClass());
        GtRotorOverlayCapability previous = rotorCapabilities.get(entry.subjectId);
        if (capability == previous) return;
        if (capability == null) {
            rotorCapabilities.remove(entry.subjectId);
        } else {
            rotorCapabilities.put(entry.subjectId, capability);
            WikiShot.LOG.info(
                "GT multiblock rotor overlay available: module={}, subject={}, capability={}, controller={}, "
                    + "drawnBy={}, states={}",
                GtMultiblockModule.ID,
                entry.subjectId,
                capability.name(),
                prototype.getClass()
                    .getName(),
                capability.targetClassName(),
                capability.states());
        }
        invalidate(entry.subjectId);
    }

    /**
     * Whether the rotor row belongs on this machine.
     *
     * <p>
     * {@code containsKey} is the right test here, unlike the coil and beacon rows: the map holds only machines that
     * are in a rotor family, so absence means "this machine has no rotor overlay", which is a real answer and the
     * common one.
     * </p>
     */
    private boolean rotorRowVisible(String subjectId) {
        return rotorCapabilities.containsKey(subjectId);
    }

    private boolean rotorSwitchable(String subjectId) {
        return rotorCapabilities.containsKey(subjectId) && rotorUnavailable(subjectId).isEmpty();
    }

    /**
     * Why the rotor row cannot be switched on this machine, or {@code ""} when it can.
     *
     * <p>
     * Two questions, not one. The GregTech entry points can be missing outright, and a family's own drawing class can
     * be missing while those are present — a version that moved {@code MTEHatchTurbine} leaves every machine relying
     * on the rotor hatch drawing nothing. Asking only the first question would leave the row clickable and produce a
     * machine with no blades and no explanation.
     * </p>
     */
    private String rotorUnavailable(String subjectId) {
        GtRotorOverlayCapability capability = rotorCapabilities.get(subjectId);
        if (capability == null) return "";
        String entryPoints = GtRotorOverlayAccess.unavailableReason();
        return entryPoints.isEmpty() ? capability.unavailableReason() : entryPoints;
    }

    /** Legal rotor states: the family's own set, or only the default when there is nothing to switch. */
    private int[] rotorValues(String subjectId) {
        GtRotorOverlayCapability capability = rotorCapabilities.get(subjectId);
        return capability == null ? new int[] { GtRotorState.DEFAULT.value } : capability.stateValues();
    }

    /** The rotor row, built from the family's own states so a two-state machine never offers a third. */
    private static SubjectParameter rotorSwitch(String tooltip, GtRotorOverlayCapability capability,
        boolean switchable) {
        List<SubjectParameterOption> options = new ArrayList<>();
        for (GtRotorState state : capability.states()) {
            // When the row cannot be switched it still has to name the state the build will produce, so the default
            // stays listed and the alternatives do not.
            if (!switchable && state != GtRotorState.DEFAULT) continue;
            options.add(new SubjectParameterOption(state.optionValue(), rotorLabel(state)));
        }
        if (options.isEmpty()) {
            options
                .add(new SubjectParameterOption(GtRotorState.DEFAULT.optionValue(), rotorLabel(GtRotorState.DEFAULT)));
        }
        return SubjectParameter.enumeration(
            ROTOR_STATE_PARAMETER,
            localized("gui.wikishot.multiblock.parameter.rotor_state"),
            tooltip,
            options,
            GtRotorState.DEFAULT.optionValue());
    }

    private static String rotorLabel(GtRotorState state) {
        switch (state) {
            case NONE:
                return localized("gui.wikishot.multiblock.parameter.rotor_state.none");
            case SPINNING:
                return localized("gui.wikishot.multiblock.parameter.rotor_state.spinning");
            default:
                return localized("gui.wikishot.multiblock.parameter.rotor_state.idle");
        }
    }

    private static String rotorTooltip(GtRotorOverlayCapability capability) {
        return localized(
            "gui.wikishot.multiblock.parameter.rotor_state.tooltip",
            Integer.valueOf(
                capability.states()
                    .size()));
    }

    private static String rotorUnavailableTooltip(String reason) {
        return localized("gui.wikishot.multiblock.parameter.rotor_state.unavailable", String.valueOf(reason));
    }

    /**
     * Re-asks BlockRenderer6343 for a subject whose channels came from the weaker fallback.
     *
     * <p>
     * Costs one map lookup and four reflective calls, so it is safe to repeat on every open. When the table has
     * appeared, the channel definitions are replaced with the full {@code 1..max} ranges and the parameter
     * revision advances so the GUI rebuilds its rows. The variants are kept: they were measured from the machine
     * itself and BlockRenderer6343 has nothing to say about them.
     * </p>
     */
    private void upgradeFromConstructableData(GtMultiblockEntry entry, Measurement existing) {
        ChannelMeasurement channels = channelsFromConstructableData(entry);
        if (channels == null) return;
        if (existing.fromConstructableData && existing.channelTierLabelsReady == channels.labelsReady
            && existing.channelTierLabels.equals(channels.labels)) return;
        measurements.put(
            entry.subjectId,
            new Measurement(
                existing.variants,
                usableTiers(entry.subjectId, channels.tiers),
                channels.labels,
                channels.labelsReady,
                "blockrenderer",
                true));
        parameterRevision.incrementAndGet();
        WikiShot.LOG.info(
            "GT multiblock channels upgraded from BlockRenderer6343: module={}, subject={}, previousSource={}, "
                + "channels={}, detail={}",
            GtMultiblockModule.ID,
            entry.subjectId,
            existing.channelSource,
            Integer.valueOf(channels.tiers.size()),
            describe(channels.tiers));
    }

    /**
     * Turns BlockRenderer6343's channel table into complete tier ranges.
     *
     * <p>
     * Every tier from one to the reported maximum is offered, with no structure comparison in between: the table
     * already says the tier exists, and two tiers that build an identical structure are still two different
     * choices to a reader of the wiki. A channel that tops out at one has nothing to choose and is dropped.
     * </p>
     *
     * @return the ranges, or {@code null} when BlockRenderer6343 has no data for this machine yet
     */
    private static ChannelMeasurement channelsFromConstructableData(GtMultiblockEntry entry) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return null;
        ConstructableDataAccess.TierData data = ConstructableDataAccess.read(entry.prototype(access));
        if (data == null) return null;
        Map<String, int[]> channels = new LinkedHashMap<>();
        Map<String, Map<Integer, String>> labels = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> channel : data.channelMaxTiers.entrySet()) {
            int maxTier = channel.getValue()
                .intValue();
            if (maxTier < 2 || maxTier > MAX_BR_TIER || channels.size() >= MAX_BR_CHANNELS) continue;
            int[] tiers = new int[maxTier];
            for (int index = 0; index < maxTier; index++) tiers[index] = index + 1;
            channels.put(channel.getKey(), tiers);
            Map<Integer, String> tierLabels = data.channelTierLabels.get(channel.getKey());
            if (tierLabels != null && !tierLabels.isEmpty()) labels.put(channel.getKey(), tierLabels);
        }
        return new ChannelMeasurement(channels, labels, data.tierLabelsReady);
    }

    private static final class ChannelMeasurement {

        private final Map<String, int[]> tiers;
        private final Map<String, Map<Integer, String>> labels;
        private final boolean labelsReady;

        private ChannelMeasurement(Map<String, int[]> tiers, Map<String, Map<Integer, String>> labels,
            boolean labelsReady) {
            this.tiers = tiers;
            this.labels = labels;
            this.labelsReady = labelsReady;
        }
    }

    /**
     * Measures one channel's tiers, at a variant where the channel actually does something.
     *
     * <p>
     * Sweeping at the first variant alone is not enough, for the same reason observing it alone is not: a machine
     * can read a channel only in a layout it builds at a later variant. At variant one such a channel changes
     * nothing, every tier fingerprints identically, and the channel would be discovered and then immediately
     * discarded — the worst of both. So each variant is tried in turn and the first sweep that finds more than
     * one distinct structure wins.
     * </p>
     *
     * <p>
     * Only the fallback pays for this. With BlockRenderer6343 present no sweep runs at all.
     * </p>
     */
    private static int[] measureChannelTiers(World source, GtMultiblockEntry entry, int[] variants,
        final String channel, long deadline) {
        int[] best = new int[] { 1 };
        for (int variantIndex = 0; variantIndex < Math.max(1, variants.length); variantIndex++) {
            if (System.nanoTime() >= deadline) break;
            final int variant = variants.length == 0 ? 1 : variants[variantIndex];
            int[] tiers = sweep(source, entry, deadline, new SweepAxis() {

                @Override
                public MultiblockStructureParameters at(int candidate) {
                    return new MultiblockStructureParameters(
                        variant,
                        Collections.singletonMap(channel, Integer.valueOf(candidate)));
                }
            });
            if (tiers.length > best.length) best = tiers;
            if (best.length > 1) break;
        }
        return best;
    }

    /**
     * Collects the union of the channels read at every discovered structure variant.
     *
     * <p>
     * One variant is not enough. A machine can read a channel only in a layout it does not build at variant one
     * — the PCB Factory's tier 3 layout is a different structure from its tier 1 — so observing the first
     * variant alone would miss it entirely and the control would never appear.
     * </p>
     */
    private static Set<String> observeChannelsAcrossVariants(World source, GtMultiblockEntry entry, int[] variants,
        long deadline) {
        Set<String> observed = new LinkedHashSet<>();
        for (int variant : variants) {
            if (System.nanoTime() >= deadline) break;
            observed.addAll(MultiblockConstructionDriver.observeChannels(source, entry, variant));
        }
        return observed;
    }

    /** One axis of a linear sweep: everything else stays at its default. */
    private interface SweepAxis {

        MultiblockStructureParameters at(int candidate);
    }

    /**
     * Builds at every candidate and keeps the ones that produced a structure no earlier candidate produced.
     *
     * <p>
     * The whole range is checked. An earlier version stopped after a few consecutive repeats, which is wrong for
     * a machine whose input does nothing in the middle of its range and something again at the top: the sweep
     * would stop before reaching the value that mattered. The only cut-off now is the shared time budget.
     * </p>
     */
    /** The most rack slices, tiers or lengths any machine is known to take through its stack size. */
    private static final int CONSTRUCT_PROBE_LIMIT = 12;

    private static int[] sweep(World source, GtMultiblockEntry entry, long deadline, SweepAxis axis) {
        return sweep(source, entry, deadline, axis, MAX_PROBE_VALUE);
    }

    private static int[] sweep(World source, GtMultiblockEntry entry, long deadline, SweepAxis axis, int limit) {
        List<Integer> distinct = new ArrayList<>();
        List<Long> fingerprints = new ArrayList<>();
        for (int candidate = 1; candidate <= limit; candidate++) {
            long fingerprint = MultiblockConstructionDriver.probeFingerprint(source, entry, axis.at(candidate));
            if (fingerprint != 0L && !fingerprints.contains(Long.valueOf(fingerprint))) {
                fingerprints.add(Long.valueOf(fingerprint));
                distinct.add(Integer.valueOf(candidate));
            }
            if (System.nanoTime() > deadline) break;
        }
        if (distinct.isEmpty()) return new int[] { 1 };
        int[] measured = new int[distinct.size()];
        for (int index = 0; index < measured.length; index++) {
            measured[index] = distinct.get(index)
                .intValue();
        }
        return measured;
    }

    private static SubjectParameter enumeration(String id, String displayName, String tooltip, int[] legal) {
        return enumeration(id, displayName, tooltip, legal, null);
    }

    private static SubjectParameter enumeration(String id, String displayName, String tooltip, int[] legal,
        Map<Integer, String> tierLabels) {
        List<SubjectParameterOption> options = new ArrayList<>();
        for (int value : legal) {
            String label = tierLabels == null ? null : tierLabels.get(Integer.valueOf(value));
            String display = label == null || label.trim()
                .isEmpty() ? Integer.toString(value) : value + " · " + label;
            options.add(new SubjectParameterOption(Integer.toString(value), display));
        }
        return SubjectParameter.enumeration(id, displayName, tooltip, options, Integer.toString(legal[0]));
    }

    /**
     * A readable label for a raw channel name.
     *
     * <p>
     * A lang key is preferred so a channel can be named properly per language; otherwise the raw id is title
     * cased, which turns {@code boroglass} into {@code Boroglass} and keeps an unknown channel legible instead of
     * showing a bare identifier. The raw id always stays in the tooltip.
     * </p>
     */
    private static String channelDisplayName(String channel) {
        String key = "gui.wikishot.multiblock.channel." + channel;
        String translated = localized(key);
        if (!translated.equals(key) && !translated.trim()
            .isEmpty()) {
            return translated;
        }
        if (channel.isEmpty()) return channel;
        return Character.toUpperCase(channel.charAt(0)) + channel.substring(1);
    }

    /**
     * Localizes a key, falling back to the key followed by its arguments.
     *
     * <p>
     * This runs on the GUI's per-frame parameter read, and {@code I18n} throws rather than returning the key when
     * the client locale is not loaded yet. A row labelled with its key is a cosmetic problem; a crash in the draw
     * loop is not.
     * </p>
     *
     * <p>
     * The arguments are kept in the fallback because they carry the information the tooltip exists for — the
     * channel id and how many tiers were measured. Dropping them would turn a degraded label into a useless one.
     * </p>
     */
    private static String localized(String key, Object... arguments) {
        try {
            return I18n.format(key, arguments);
        } catch (RuntimeException | LinkageError unavailable) {
            if (arguments == null || arguments.length == 0) return key;
            StringBuilder fallback = new StringBuilder(key);
            for (Object argument : arguments) {
                fallback.append(' ')
                    .append(argument);
            }
            return fallback.toString();
        }
    }

    private static String describe(Map<String, int[]> channels) {
        if (channels.isEmpty()) return "-";
        StringBuilder detail = new StringBuilder();
        for (Map.Entry<String, int[]> entry : channels.entrySet()) {
            if (detail.length() > 0) detail.append(", ");
            detail.append(entry.getKey())
                .append('=')
                .append(Arrays.toString(entry.getValue()));
        }
        return detail.toString();
    }
}
