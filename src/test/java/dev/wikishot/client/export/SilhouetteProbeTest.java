package dev.wikishot.client.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.IntBuffer;

import org.junit.jupiter.api.Test;

class SilhouetteProbeTest {

    @Test
    void readsBottomUpWithTheOriginalAlphaThresholdAndOutlierTrim() {
        int width = 42;
        int height = 32;
        IntBuffer pixels = IntBuffer.allocate(width * height);
        for (int y = 2; y <= 21; y++) {
            for (int x = 5; x <= 29; x++) pixels.put((height - 1 - y) * width + x, 0x09000000);
        }
        pixels.put(0, 0xff000000);
        pixels.put(width - 1, 0x08ffffff);
        SilhouetteCameraCalibrator.Silhouette result = SilhouetteCameraCalibrator.Silhouette
            .measure(pixels, width, height);
        assertTrue(result.valid);
        assertEquals(5, result.minX);
        assertEquals(29, result.maxX);
        assertEquals(2, result.minY);
        assertEquals(21, result.maxY);
    }

    @Test
    void rejectsFewerThanSixteenVisiblePixels() {
        IntBuffer pixels = IntBuffer.allocate(16);
        for (int i = 0; i < 15; i++) pixels.put(i, 0xff000000);
        assertFalse(SilhouetteCameraCalibrator.Silhouette.measure(pixels, 4, 4).valid);
    }
}
