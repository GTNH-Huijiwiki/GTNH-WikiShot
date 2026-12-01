package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import dev.wikishot.selection.BlockPosition;

class GtRuntimeBlockCapabilitiesTest {

    private final GtRuntimeBlockCapabilities capabilities = new GtRuntimeBlockCapabilities();

    @Test
    void failedCoilProbeCanBeRetriedAndAnEmptyStructureIsRemembered() {
        assertFalse(capabilities.probeCoils("", () -> null));
        assertFalse(capabilities.coils.visible());
        assertTrue(capabilities.probeCoils("", GtHeatingCoilPlan::empty));
        assertFalse(capabilities.probeCoils("", () -> fail("A measured machine was built again")));
        assertFalse(capabilities.coils.visible());
        assertNull(capabilities.coils.editableValues());
        assertArrayEquals(new int[] { GtCoilRuntimeState.STOPPED.value }, capabilities.coils.values());
    }

    @Test
    void unavailableAdapterSkipsTheProbeAndPreservesPreviouslyFoundBeacons() {
        assertFalse(capabilities.probeBeacons("missing", () -> fail("Unavailable adapter started a build")));
        assertFalse(capabilities.beacons.visible());
        assertFalse(capabilities.probeBeacons("", () -> null));
        BlockPosition[] positions = { new BlockPosition(0, 0, 0), new BlockPosition(1, 0, 0) };
        BeaconBeamPlan plan = BeaconBeamPlan
            .scan(positions, new boolean[] { true, true }, new boolean[] { true, false });
        assertTrue(capabilities.probeBeacons("", () -> plan));
        assertTrue(capabilities.beacons.visible());
        assertArrayEquals(
            new int[] { BeaconBeamState.OFF.value, BeaconBeamState.ON.value },
            capabilities.beacons.editableValues());
        assertEquals(1, capabilities.coveredBeacons());
        assertFalse(capabilities.coils.visible());

        assertFalse(capabilities.probeBeacons("missing", () -> fail("Known beacons were probed again")));
        assertTrue(capabilities.beacons.visible());
        assertEquals("missing", capabilities.beacons.unavailableReason());
        assertNull(capabilities.beacons.editableValues());
        assertArrayEquals(new int[] { BeaconBeamState.OFF.value }, capabilities.beacons.values());
        assertEquals(1, capabilities.coveredBeacons());
    }
}
