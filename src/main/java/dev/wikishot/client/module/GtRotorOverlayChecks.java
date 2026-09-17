package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline verification of the rotor overlay parameter.
 *
 * <p>
 * This pack has no test source set and no JUnit reachable offline, so the checks live here instead: they touch
 * nothing but {@link GtRotorState}, {@link GtRotorOverlayCapability}, {@link MultiblockStructureParameters} and the
 * two state enums those name, none of which import Minecraft, and they can therefore be compiled and run with
 * nothing but a JDK:
 * </p>
 *
 * <pre>
 * javac -d out -cp build/classes/java/main \
 *   src/main/java/dev/wikishot/client/module/GtRotorState.java \
 *   src/main/java/dev/wikishot/client/module/GtRotorOverlayCapability.java \
 *   src/main/java/dev/wikishot/client/module/MultiblockStructureParameters.java \
 *   src/main/java/dev/wikishot/client/module/GtCoilRuntimeState.java \
 *   src/main/java/dev/wikishot/client/module/BeaconBeamState.java \
 *   src/main/java/dev/wikishot/client/module/GtRotorOverlayChecks.java
 * java -cp out dev.wikishot.client.module.GtRotorOverlayChecks
 * </pre>
 *
 * <p>
 * The two state enums are listed rather than taken from {@code build/classes/java/main}, because
 * {@link MultiblockStructureParameters} names them and the run above uses {@code out} alone. They are pure enums
 * with no imports, and the point of listing them is that {@code out} has to stand on its own; a run that also
 * carried the build output would pass while hiding the fact that this file cannot be exercised from a clean
 * checkout.
 * </p>
 *
 * <p>
 * What it can and cannot prove is worth stating. It proves the parameter surface: that the families offer different
 * state sets, that the centrifuge is never offered an empty shell, that the rotor hatch is the one family drawn by a
 * block other than its controller, that no controller is claimed by two families, and that only the two states a user
 * has to ask for change a cache key or an export name. It cannot prove the overlay is registered — that needs a
 * client with GregTech loaded and a picture looked at, which is why the scene reports its own registration count
 * instead.
 * </p>
 */
final class GtRotorOverlayChecks {

    private final List<String> failures = new ArrayList<>();

    private GtRotorOverlayChecks() {}

    /** Runs every check. An empty list means all of them passed. */
    static List<String> run() {
        GtRotorOverlayChecks checks = new GtRotorOverlayChecks();
        checks.defaultIsIdleAndKeepsThePreviousKeys();
        checks.theTwoAskedForStatesChangeKeysAndNames();
        checks.theFamiliesOfferDifferentStates();
        checks.theCentrifugeIsNeverOfferedAnEmptyShell();
        checks.statesOutsideAFamilyFallBackToTheDefault();
        checks.stateValuesMatchTheStates();
        checks.nonRotorsAreNotAFamily();
        checks.familiesDifferInTheCallsTheyNeed();
        checks.onlyTheRotorHatchDrawsFromAnotherBlock();
        checks.noControllerIsClaimedTwice();
        checks.aMachineWithoutTheParameterIsUntouched();
        return Collections.unmodifiableList(new ArrayList<>(checks.failures));
    }

    public static void main(String[] arguments) {
        List<String> failures = run();
        if (failures.isEmpty()) {
            System.out.println("PASS: all rotor overlay checks");
            return;
        }
        for (String failure : failures) System.out.println("FAIL: " + failure);
        System.exit(1);
    }

    /** Idle is the default, and the default leaves both the cache key and the export stem exactly as they were. */
    private void defaultIsIdleAndKeepsThePreviousKeys() {
        expect("idle is the default state", GtRotorState.DEFAULT == GtRotorState.IDLE, GtRotorState.DEFAULT.name());
        expect(
            "the default adds no cache token",
            GtRotorState.DEFAULT.cacheToken()
                .isEmpty(),
            GtRotorState.DEFAULT.cacheToken());
        expect(
            "the default adds no export token",
            GtRotorState.DEFAULT.exportToken()
                .isEmpty(),
            GtRotorState.DEFAULT.exportToken());
        // The telescoping constructors are what a caller who knows nothing about this parameter gets, so the two
        // have to agree: otherwise simply adding the parameter would rename every existing export.
        expect(
            "a build that never mentions the rotor agrees with an idle one",
            parameters(GtRotorState.DEFAULT).cacheKey()
                .equals(legacyParameters().cacheKey()),
            parameters(GtRotorState.DEFAULT).cacheKey() + " vs " + legacyParameters().cacheKey());
        expect(
            "and so does its export stem",
            parameters(GtRotorState.DEFAULT).exportSummary()
                .equals(legacyParameters().exportSummary()),
            parameters(GtRotorState.DEFAULT).exportSummary() + " vs " + legacyParameters().exportSummary());
    }

    /** The two states a user has to ask for are the two that must never share a cache entry or a file name. */
    private void theTwoAskedForStatesChangeKeysAndNames() {
        for (GtRotorState state : new GtRotorState[] { GtRotorState.NONE, GtRotorState.SPINNING }) {
            MultiblockStructureParameters asked = parameters(state);
            expect(
                state + " adds a cache token",
                !state.cacheToken()
                    .isEmpty(),
                state.cacheToken());
            expect(
                state + " reaches the cache key",
                asked.cacheKey()
                    .contains(state.cacheToken()),
                asked.cacheKey());
            expect(
                state + " reaches the export stem",
                asked.exportSummary()
                    .contains(state.exportToken()),
                asked.exportSummary());
            expect(
                state + " is not the default key",
                !asked.cacheKey()
                    .equals(parameters(GtRotorState.DEFAULT).cacheKey()),
                asked.cacheKey());
        }
        expect(
            "the two asked-for states are distinct keys",
            !parameters(GtRotorState.NONE).cacheKey()
                .equals(parameters(GtRotorState.SPINNING).cacheKey()),
            parameters(GtRotorState.NONE).cacheKey() + " vs " + parameters(GtRotorState.SPINNING).cacheKey());
    }

    /** The families are not the same control, and the panel is built from the family rather than a fixed set. */
    private void theFamiliesOfferDifferentStates() {
        expect(
            "the turbine family offers three states",
            GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.states()
                .size() == 3,
            GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.states()
                .toString());
        expect(
            "the centrifuge family offers two",
            GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.states()
                .size() == 2,
            GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.states()
                .toString());
        expect(
            "the rotor hatch offers three",
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.states()
                .size() == 3,
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.states()
                .toString());
        expect(
            "the turbine family includes the empty shell",
            GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.supports(GtRotorState.NONE),
            "");
        // The hatch draws from the same three icon sets as the large turbine, so it has an empty shell too: offering
        // only two states here would silently make the third unreachable.
        expect(
            "so does the rotor hatch",
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.supports(GtRotorState.NONE),
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.states()
                .toString());
        for (GtRotorOverlayCapability capability : GtRotorOverlayCapability.values()) {
            expect(capability + " defaults to idle", capability.defaultState() == GtRotorState.IDLE, "");
        }
    }

    /** The centrifuge always has blades, so offering it "no rotor" would be a control that draws a lie. */
    private void theCentrifugeIsNeverOfferedAnEmptyShell() {
        expect(
            "the centrifuge does not offer no-rotor",
            !GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.supports(GtRotorState.NONE),
            GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.states()
                .toString());
        for (int value : GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.stateValues()) {
            expect(
                "the centrifuge's value " + value + " is not the no-rotor state",
                value != GtRotorState.NONE.value,
                Integer.toString(value));
        }
    }

    /** A request outside a family is not rejected with an exception; it lands on the family's own default. */
    private void statesOutsideAFamilyFallBackToTheDefault() {
        expect("an unknown value falls back to the default", GtRotorState.fromValue(99) == GtRotorState.DEFAULT, "");
        expect("a negative value falls back too", GtRotorState.fromValue(-1) == GtRotorState.DEFAULT, "");
        expect(
            "null is not supported by any family",
            !GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.supports(null),
            "");
        for (GtRotorState state : GtRotorState.values()) {
            expect(
                state + " round-trips through its value",
                GtRotorState.fromValue(state.value) == state,
                Integer.toString(state.value));
        }
    }

    /** The values a panel offers are the states it claims, in order, with no duplicates. */
    private void stateValuesMatchTheStates() {
        for (GtRotorOverlayCapability capability : GtRotorOverlayCapability.values()) {
            List<GtRotorState> states = capability.states();
            int[] values = capability.stateValues();
            expect(
                capability + " has one value per state",
                values.length == states.size(),
                values.length + " vs " + states.size());
            for (int index = 0; index < values.length; index++) {
                expect(
                    capability + " value " + index + " matches its state",
                    values[index] == states.get(index).value,
                    values[index] + " vs " + states.get(index).value);
            }
            for (int first = 0; first < values.length; first++) {
                for (int second = first + 1; second < values.length; second++) {
                    expect(
                        capability + " values are distinct",
                        values[first] != values[second],
                        values[first] + " vs " + values[second]);
                }
            }
        }
    }

    /** A machine that is not in a family gets no capability, which is what keeps its picture untouched. */
    private void nonRotorsAreNotAFamily() {
        expect("null has no capability", GtRotorOverlayCapability.of(null) == null, "");
        expect("a class in no family has no capability", GtRotorOverlayCapability.of(String.class) == null, "");
        expect("an unrelated class has no capability either", GtRotorOverlayCapability.of(this.getClass()) == null, "");
    }

    /** The record of which calls a family needs is what the switch is driven from, so it must not be decorative. */
    private void familiesDifferInTheCallsTheyNeed() {
        expect(
            "the turbines need the custom-data byte",
            GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.needsCustomDataByte(),
            "");
        expect(
            "the centrifuge does not",
            !GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.needsCustomDataByte(),
            "");
        // The hatch carries its rotor flag in a field instead and reaches the table through onTextureUpdate(), so if
        // this ever flips the switch would start reading a foreign protocol at the hatch.
        expect(
            "the rotor hatch does not either",
            !GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.needsCustomDataByte(),
            "");
        expect(
            "only the rotor hatch names a presence field",
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.needsPresenceField()
                && !GtRotorOverlayCapability.LARGE_TURBINE_THREE_STATE.needsPresenceField()
                && !GtRotorOverlayCapability.INDUSTRIAL_CENTRIFUGE_TWO_STATE.needsPresenceField(),
            GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE.presenceFieldName());
        Map<String, String> drawing = new LinkedHashMap<>();
        for (GtRotorOverlayCapability capability : GtRotorOverlayCapability.values()) {
            String target = capability.targetClassName();
            expect(capability + " names a drawing class", !target.isEmpty(), "");
            String previous = drawing.put(target, capability.name());
            expect(target + " is drawn by one family only", previous == null, previous + " and " + capability);
        }
    }

    /**
     * The rotor hatch is the family whose drawing block is a different class from the machine; the other two draw
     * from their own controller.
     *
     * <p>
     * Both directions are worth pinning, because they fail in opposite ways: point the hatch row at the controller
     * and nothing is ever drawn, point a turbine row at some other block and the row stops appearing at all.
     * </p>
     */
    private void onlyTheRotorHatchDrawsFromAnotherBlock() {
        for (GtRotorOverlayCapability capability : GtRotorOverlayCapability.values()) {
            boolean drawsFromItsController = false;
            for (String controller : capability.controllerClassNames()) {
                if (controller.equals(capability.targetClassName())) drawsFromItsController = true;
            }
            boolean expectedToDrawItself = capability != GtRotorOverlayCapability.ROTOR_HATCH_THREE_STATE;
            expect(
                capability + (expectedToDrawItself ? " draws from its own controller" : " is drawn by another block"),
                drawsFromItsController == expectedToDrawItself,
                capability.targetClassName());
        }
    }

    /**
     * No controller may be listed by two families.
     *
     * <p>
     * {@code of} answers with the first family that claims a class, so an overlap would not fail — it would quietly
     * hand the machine the wrong state set, which is the kind of fault that reads as "the row is odd" and nothing
     * more.
     * </p>
     */
    private void noControllerIsClaimedTwice() {
        Map<String, String> claimed = new LinkedHashMap<>();
        for (GtRotorOverlayCapability capability : GtRotorOverlayCapability.values()) {
            String[] controllers = capability.controllerClassNames();
            expect(capability + " claims at least one controller", controllers.length > 0, "");
            for (String controller : controllers) {
                expect(capability + " names a non-empty controller", !controller.isEmpty(), "");
                String previous = claimed.put(controller, capability.name());
                expect(
                    controller + " is claimed by one family only",
                    previous == null,
                    previous + " and " + capability);
            }
        }
    }

    /** Any state is accepted by the parameter; which of them a machine can honour is the capability's business. */
    private void aMachineWithoutTheParameterIsUntouched() {
        for (GtRotorState state : GtRotorState.values()) {
            expect(
                "the parameter carries " + state + " whatever the machine is",
                parameters(state).rotorState == state,
                parameters(state).rotorState.name());
        }
        expect(
            "a null state is read as the default rather than kept as null",
            new MultiblockStructureParameters(
                1,
                Collections.<String, Integer>emptyMap(),
                false,
                null,
                null,
                null).rotorState == GtRotorState.DEFAULT,
            "");
    }

    private void expect(String what, boolean condition, String detail) {
        if (condition) return;
        failures.add(what + (detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    private static MultiblockStructureParameters parameters(GtRotorState rotorState) {
        Map<String, Integer> channels = new LinkedHashMap<>();
        channels.put("glass", Integer.valueOf(2));
        return new MultiblockStructureParameters(
            3,
            channels,
            false,
            GtCoilRuntimeState.STOPPED,
            BeaconBeamState.OFF,
            rotorState);
    }

    /** The constructor a caller who has never heard of the rotor parameter uses. */
    private static MultiblockStructureParameters legacyParameters() {
        Map<String, Integer> channels = new LinkedHashMap<>();
        channels.put("glass", Integer.valueOf(2));
        return new MultiblockStructureParameters(3, channels);
    }
}
