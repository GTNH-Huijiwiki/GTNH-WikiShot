package dev.wikishot.client.module;

import java.util.OptionalInt;
import java.util.function.Supplier;

/** Heating coils and beacons discovered in one machine's measured structure. */
final class GtRuntimeBlockCapabilities {

    final Switch coils = new Switch(GtCoilRuntimeState.STOPPED.value, GtCoilRuntimeState.WORKING.value);
    final Switch beacons = new Switch(BeaconBeamState.OFF.value, BeaconBeamState.ON.value);
    private volatile int coveredBeacons;

    /** Returns true on the first completed scan, including a scan that found zero coils. */
    boolean probeCoils(String unavailableReason, Supplier<GtHeatingCoilPlan> probe) {
        if (!coils.needsProbe(unavailableReason)) return false;
        GtHeatingCoilPlan plan = probe.get();
        if (plan == null) return false;
        coils.matches = OptionalInt.of(plan.size());
        return true;
    }

    /** Returns true on the first completed scan. Only the counts are kept after the probe world is released. */
    boolean probeBeacons(String unavailableReason, Supplier<BeaconBeamPlan> probe) {
        if (!beacons.needsProbe(unavailableReason)) return false;
        BeaconBeamPlan plan = probe.get();
        if (plan == null) return false;
        coveredBeacons = plan.blockedCount();
        beacons.matches = OptionalInt.of(plan.size());
        return true;
    }

    int coveredBeacons() {
        return coveredBeacons;
    }

    static final class Switch {

        private final int[] defaultOnly;
        private final int[] choices;
        private volatile OptionalInt matches = OptionalInt.empty();
        private volatile String unavailableReason = "";

        private Switch(int inactive, int active) {
            defaultOnly = new int[] { inactive };
            choices = new int[] { inactive, active };
        }

        private boolean needsProbe(String reason) {
            unavailableReason = reason;
            return reason.isEmpty() && !matches.isPresent();
        }

        int count() {
            return matches.orElse(0);
        }

        boolean visible() {
            return count() > 0;
        }

        boolean switchable() {
            return visible() && unavailableReason.isEmpty();
        }

        String unavailableReason() {
            return unavailableReason;
        }

        int[] values() {
            return switchable() ? choices : defaultOnly;
        }

        int[] editableValues() {
            return switchable() ? choices : null;
        }
    }
}
