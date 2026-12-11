package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Collections;

import org.junit.jupiter.api.Test;

import dev.wikishot.client.validation.RegionPassContractFixture;

class RenderContractTest {

    @Test
    void beaconBeam() {
        assertEquals(Collections.emptyList(), BeaconBeamChecks.run());
    }

    @Test
    void heatingCoils() {
        assertEquals(Collections.emptyList(), GtCoilRuntimeChecks.run());
    }

    @Test
    void rotorOverlay() {
        assertEquals(Collections.emptyList(), GtRotorOverlayChecks.run());
    }

    @Test
    void regionRenderPasses() {
        RegionPassContractFixture.main(new String[0]);
    }
}
