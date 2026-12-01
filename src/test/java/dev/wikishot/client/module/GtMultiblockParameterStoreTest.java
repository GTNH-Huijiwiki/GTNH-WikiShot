package dev.wikishot.client.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;

import org.junit.jupiter.api.Test;

class GtMultiblockParameterStoreTest {

    private final GtMultiblockEntry entry = new GtMultiblockEntry(
        "measured",
        -1,
        "machine",
        "",
        "test.Machine",
        false,
        false,
        Collections.emptyList());
    private final GtMultiblockParameterStore store = new GtMultiblockParameterStore();

    @Test
    void unknownSubjectsOnlyExposeDefaults() {
        String subject = "unopened";
        assertTrue(
            store.parameters(subject)
                .isEmpty());
        assertFalse(store.hasParameters(subject));
        assertEquals(1, store.structureParameters(subject).triggerStackSize);
        assertFalse(store.apply(subject, GtMultiblockParameterStore.VARIANT_PARAMETER, "2"));
        assertFalse(store.reset(subject));
        assertEquals(0L, store.contentRevision(subject));
        assertEquals(0L, store.revision());
    }

    @Test
    void firstMeasurementAndReopenKeepAnEarlierContentRevision() {
        store.touch(entry.subjectId);
        long first = store.contentRevision(entry.subjectId);
        store.touch("other");
        long other = store.contentRevision("other");
        long beforeMeasurement = store.revision();
        assertTrue(other > first);

        store.ensureMeasured(null, entry);
        assertTrue(store.revision() > beforeMeasurement);
        assertEquals(first, store.contentRevision(entry.subjectId));
        long measured = store.revision();
        store.ensureMeasured(null, entry);
        assertEquals(measured, store.revision());
        assertEquals(first, store.contentRevision(entry.subjectId));
        assertFalse(store.reset(entry.subjectId));

        store.touch(entry.subjectId);
        assertTrue(store.contentRevision(entry.subjectId) > other);
        assertEquals(other, store.contentRevision("other"));
    }

    @Test
    void delayedChannelTableKeepsSelectionsAcrossUpgradesAndSeparatesExportOverrides() {
        Iterator<GtMultiblockParameterStore.ChannelMeasurement> tables = Arrays
            .asList(null, glassTiers(false, 1, 2), glassTiers(true, 1, 2, 3))
            .iterator();
        GtMultiblockParameterStore machines = new GtMultiblockParameterStore(machine -> tables.next());
        String subject = entry.subjectId;
        String glass = GtMultiblockParameterStore.CHANNEL_PREFIX + "glass";
        machines.ensureMeasured(null, entry);
        assertFalse(machines.hasParameters(subject));
        machines.ensureMeasured(null, entry);
        assertTrue(machines.hasParameters(subject));
        assertTrue(machines.apply(subject, glass, "2"));
        long contentRevision = machines.contentRevision(subject);
        long parameterRevision = machines.revision();

        machines.ensureMeasured(null, entry);
        assertTrue(machines.revision() > parameterRevision);
        assertEquals(contentRevision, machines.contentRevision(subject));
        assertEquals(
            "2",
            machines.parameters(subject)
                .value(glass));
        assertEquals(
            Collections.singletonMap("glass", 2),
            machines.structureParameters(subject)
                .channelTiers());
        assertEquals(
            Collections.singletonMap("glass", 1),
            machines.defaultParameters(subject)
                .channelTiers());
        assertEquals(
            Collections.singletonMap("glass", 3),
            machines.structureParameters(subject, Collections.singletonMap(glass, " 3 "))
                .channelTiers());
        assertEquals(
            Collections.singletonMap("glass", 1),
            machines.structureParameters(subject, Collections.singletonMap(glass, "invalid"))
                .channelTiers());
        machines.ensureMeasured(null, entry);
        assertEquals(
            "2",
            machines.parameters(subject)
                .value(glass));

        assertTrue(machines.reset(subject));
        assertTrue(machines.contentRevision(subject) > contentRevision);
        assertEquals(
            "1",
            machines.parameters(subject)
                .value(glass));
        assertFalse(machines.reset(subject));
    }

    private static GtMultiblockParameterStore.ChannelMeasurement glassTiers(boolean labelsReady, int... tiers) {
        return new GtMultiblockParameterStore.ChannelMeasurement(
            Collections.singletonMap("glass", tiers),
            Collections.emptyMap(),
            labelsReady);
    }
}
