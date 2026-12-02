package dev.wikishot.client.gui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;

class GuiConfigStoresTest {

    private static final String PREFERENCES = "gui-preferences.json";
    private static final String PRESETS = "camera-presets.json";
    private static final String COLORS = "background-colors.json";
    private static final CameraInteractionState CAMERA = CameraInteractionState.orthographic(-45, 35);

    @TempDir
    Path game;
    private Path directory;

    @BeforeEach
    void setUp() throws IOException {
        directory = Files.createDirectories(game.resolve("config/wikishot"));
    }

    @Test
    void newerFilesSurviveClosingTheGuiAndRejectInteractiveSaves() throws IOException {
        String future = "{\"schemaVersion\":2,\"futureSetting\":\"keep\"}";
        for (String name : Arrays.asList(PREFERENCES, PRESETS, COLORS)) write(name, future);

        GuiPreferencesStore preferences = new GuiPreferencesStore(game.toFile());
        preferences.observe("region", "current");
        preferences.save();
        CameraPresetStore presets = new CameraPresetStore(game.toFile());
        assertThrows(IOException.class, () -> presets.create("region", "side", CAMERA));
        assertTrue(
            presets.presetsFor("region")
                .isEmpty());
        BackgroundColorStore colors = new BackgroundColorStore(game.toFile());
        assertThrows(IOException.class, () -> colors.create(1, 2, 3));
        assertEquals(0, colors.size());

        for (String name : Arrays.asList(PREFERENCES, PRESETS, COLORS)) {
            assertArrayEquals(bytes(future), Files.readAllBytes(directory.resolve(name)));
            assertTrue(backups(name).isEmpty());
        }
        write(PRESETS, "{\"schemaVersion\":1,\"presets\":[]}");
        new CameraPresetStore(game.toFile()).create("region", "side", CAMERA);
        assertEquals(
            1,
            new CameraPresetStore(game.toFile()).presetsFor("region")
                .size());
    }

    @Test
    void invalidPreferenceValuesLeaveValidSelectionsAndSettingsAvailable() throws IOException {
        String original = "{\"schemaVersion\":1,\"debugOpen\":true,\"imageFormat\":\"webp\","
            + "\"lastModuleId\":\"region\",\"selectedSubjects\":{\"region\":\"first\",\"bad\":{}},"
            + "\"recentSubjects\":{\"bad\":99,\"region\":[\"first\",null,\"second\"]}}";
        write(PREFERENCES, original);
        GuiPreferencesStore preferences = new GuiPreferencesStore(game.toFile());
        assertTrue(preferences.debugOpen());
        assertEquals("webp", preferences.imageFormat());
        assertEquals("region", preferences.lastModuleId());
        assertEquals("first", preferences.selectedSubject("region"));
        assertEquals(Arrays.asList("first", "second"), preferences.recentSubjects("region"));
        preferences.save();
        assertArrayEquals(bytes(original), Files.readAllBytes(directory.resolve(PREFERENCES)));
        assertTrue(backups(PREFERENCES).isEmpty());

        preferences.setFastStructureWebp(false);
        preferences.save();
        assertOriginalBackup(PREFERENCES, original);
        GuiPreferencesStore reopened = new GuiPreferencesStore(game.toFile());
        assertEquals(Boolean.FALSE, reopened.fastStructureWebp());
        assertTrue(reopened.debugOpen());
        assertEquals(Arrays.asList("first", "second"), reopened.recentSubjects("region"));
        reopened.setDebugOpen(false);
        reopened.save();
        assertOriginalBackup(PREFERENCES, original);
    }

    @Test
    void mixedCameraPresetsRetainEditableEntriesAndTheExactOriginal() throws IOException {
        String original = "{\"schemaVersion\":1,\"presets\":[null,{\"id\":\"top\",\"moduleId\":\"region\","
            + "\"name\":\"旧预设\",\"camera\":{\"projection\":\"ORTHOGRAPHIC\",\"azimuth\":0,"
            + "\"elevation\":85,\"orthographicScale\":1}}]}";
        write(PRESETS, original);
        CameraPresetStore presets = new CameraPresetStore(game.toFile());
        CameraPreset loaded = presets.presetsFor("region")
            .get(0);
        assertEquals("旧预设", loaded.name);
        presets.update(loaded, "new", CAMERA);
        assertOriginalBackup(PRESETS, original);
        CameraPreset saved = new CameraPresetStore(game.toFile()).presetsFor("region")
            .get(0);
        assertEquals("new", saved.name);
        assertEquals(CAMERA.azimuth, saved.camera.azimuth);
    }

    @Test
    void rejectingAColourDoesNotHideLaterValidEntries() throws IOException {
        String original = "{\"schemaVersion\":1,\"colors\":[{\"id\":\"one\",\"name\":\"One\",\"red\":1,\"green\":2,\"blue\":3},"
            + "{\"id\":\"two\",\"name\":\"Duplicate RGB\",\"red\":1,\"green\":2,\"blue\":3},"
            + "{\"id\":\"two\",\"name\":\"Two\",\"red\":4,\"green\":5,\"blue\":6}]}";
        write(COLORS, original);
        BackgroundColorStore colors = new BackgroundColorStore(game.toFile());
        assertEquals(2, colors.size());
        colors.delete(colors.findByRgb(1, 2, 3));
        assertOriginalBackup(COLORS, original);
        BackgroundColorStore reopened = new BackgroundColorStore(game.toFile());
        assertEquals(1, reopened.size());
        assertEquals("two", reopened.findByRgb(4, 5, 6).id);
    }

    @Test
    void fractionalAndOverflowingRgbChannelsRetainTheOriginalOnRepair() throws IOException {
        String original = "{\"schemaVersion\":1,\"colors\":["
            + "{\"id\":\"fraction\",\"name\":\"Fraction\",\"red\":1.5,\"green\":0,\"blue\":0},"
            + "{\"id\":\"overflow\",\"name\":\"Overflow\",\"red\":0,\"green\":4294967298,\"blue\":0},"
            + "{\"id\":\"ok\",\"name\":\"Valid\",\"red\":4,\"green\":5,\"blue\":6}]}";
        write(COLORS, original);
        BackgroundColorStore colors = new BackgroundColorStore(game.toFile());
        assertEquals(1, colors.size());
        colors.delete(colors.findByRgb(4, 5, 6));
        assertOriginalBackup(COLORS, original);
        assertEquals(0, new BackgroundColorStore(game.toFile()).size());
    }

    @Test
    void subsequentRepairsKeepEarlierBackups() throws IOException {
        write(PRESETS, "broken {");
        new CameraPresetStore(game.toFile()).create("region", "one", CAMERA);
        assertOriginalBackup(PRESETS, "broken {");
        Path firstBackup = backups(PRESETS).get(0);

        write(PRESETS, "[");
        new CameraPresetStore(game.toFile()).create("region", "two", CAMERA);
        List<Path> copies = backups(PRESETS);
        assertEquals(2, copies.size());
        assertTrue(copies.remove(firstBackup));
        assertArrayEquals(bytes("broken {"), Files.readAllBytes(firstBackup));
        assertArrayEquals(bytes("["), Files.readAllBytes(copies.get(0)));
        assertEquals(
            "two",
            new CameraPresetStore(game.toFile()).presetsFor("region")
                .get(0).name);
    }

    @Test
    void failedSaveDoesNotPublishAnEditAndCanBeRetried() throws IOException {
        String original = "{\"schemaVersion\":1,\"presets\":[]}";
        write(PRESETS, original);
        CameraPresetStore presets = new CameraPresetStore(game.toFile());
        String replacement = "{\"schemaVersion\":2}";
        write(PRESETS, replacement);
        assertThrows(IOException.class, () -> presets.create("region", "side", CAMERA));
        assertTrue(
            presets.presetsFor("region")
                .isEmpty());
        assertArrayEquals(bytes(replacement), Files.readAllBytes(directory.resolve(PRESETS)));
        assertTrue(backups(PRESETS).isEmpty());

        write(PRESETS, original);
        assertEquals("side", presets.create("region", "side", CAMERA).name);
        assertEquals(
            1,
            new CameraPresetStore(game.toFile()).presetsFor("region")
                .size());
    }

    private void write(String name, String contents) throws IOException {
        Files.write(directory.resolve(name), bytes(contents));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private List<Path> backups(String name) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> backups = Files.newDirectoryStream(directory, name + ".*.bak")) {
            for (Path backup : backups) files.add(backup);
        }
        return files;
    }

    private void assertOriginalBackup(String name, String contents) throws IOException {
        List<Path> files = backups(name);
        assertEquals(1, files.size());
        assertArrayEquals(bytes(contents), Files.readAllBytes(files.get(0)));
    }
}
