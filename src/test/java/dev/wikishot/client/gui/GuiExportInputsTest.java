package dev.wikishot.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;

import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.resources.SimpleReloadableResourceManager;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.render.CameraState;

class GuiExportInputsTest {

    @BeforeAll
    static void loadMessages() {
        SimpleReloadableResourceManager resources = new SimpleReloadableResourceManager(null);
        resources.reloadResourcePack(new FolderResourcePack(new File("src/main/resources")));
        new LanguageManager(null, "en_US").onResourceManagerReload(resources);
    }

    @Test
    void rejectsTheOversizedDraftEvenAfterTheWidthWasAccepted() {
        OutputSettings initial = new OutputSettings(1024, 1024, BackgroundSettings.transparent(), true);
        OutputSettings preview = GuiExportInputs.output(initial, "8192", "1024");
        assertEquals(8192, preview.width);
        assertEquals(1024, preview.height);
        assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.output(preview, "8192", "8192"));
        assertTrue(
            assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.output(preview, "8192", "")).getMessage()
                .contains("height"));
        OutputSettings corrected = GuiExportInputs.output(preview, "8192", "2048");
        assertEquals(2048, corrected.height);
        assertTrue(corrected.fastStructureWebp);
        assertSame(preview.background, corrected.background);
    }

    @Test
    void rejectsNonfiniteOrOutOfRangeCameraTextAndAcceptsACorrection() {
        CameraInteractionState current = CameraInteractionState.orthographic(0, 15);
        for (String azimuth : new String[] { "NaN", "1e39", "-", "" }) {
            assertTrue(
                assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.camera(current, azimuth, "15", "1"))
                    .getMessage()
                    .contains("azimuth"));
        }
        assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.camera(current, "0", "89", "1"));
        assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.camera(current, "0", "15", "0"));
        assertEquals(-90.0F, GuiExportInputs.camera(current, "270", "15", "1").azimuth);
    }

    @Test
    void aLargePresetAzimuthSurvivesTheTextFieldLengthLimit() {
        for (float value : new float[] { 1.2345679e17F, -Float.MAX_VALUE }) {
            CameraInteractionState current = CameraInteractionState.orthographic(value, 15);
            String azimuth = GuiExportInputs.angleText(value);
            assertTrue(azimuth.length() <= 16);
            assertSame(current, GuiExportInputs.camera(current, azimuth, "15", "1"));
            assertEquals(value, GuiExportInputs.camera(current, azimuth, "25", "1").azimuth);
        }
    }

    @Test
    void roundedFieldsKeepThePrecisePresetWhenEditingAnotherField() {
        CameraInteractionState current = new CameraInteractionState(
            CameraState.Projection.ORTHOGRAPHIC,
            8.274F,
            88.975F,
            1.0F,
            1.238,
            1.0,
            45.0F,
            0.1,
            0.2,
            0.3,
            0.11,
            -0.12);
        String elevation = GuiExportInputs.elevationText(current.elevation);
        assertTrue(Float.parseFloat(elevation) < CameraInteractionState.ELEVATION_LIMIT);
        assertThrows(IllegalArgumentException.class, () -> GuiExportInputs.camera(current, "8.3", "89.0", "1.24"));
        assertSame(current, GuiExportInputs.camera(current, "8.3", elevation, "1.24"));
        CameraInteractionState edited = GuiExportInputs.camera(current, "60", elevation, "1.24");
        assertEquals(60.0F, edited.azimuth);
        assertEquals(current.elevation, edited.elevation);
        assertEquals(current.orthographicScale, edited.orthographicScale);
        assertEquals(current.screenOffsetX, edited.screenOffsetX);
        assertEquals(current.roll, edited.roll);
    }
}
