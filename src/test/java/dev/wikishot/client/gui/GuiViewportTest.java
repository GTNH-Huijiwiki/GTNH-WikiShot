package dev.wikishot.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GuiViewportTest {

    @Test
    void vanillaDoubleScaleAtTheDefaultWindowUsesPhysicalPixelsForControls() {
        GuiViewport viewport = GuiViewport.fit(427, 240, 854, 480);
        assertEquals(854, viewport.width);
        assertEquals(480, viewport.height);
        assertEquals(102, viewport.mouseX(102, 854));
        assertEquals(160, viewport.mouseY(319, 480));
    }

    @Test
    void retainsVanillaScaleWhenItFitsAndPrefersAWholePixelScaleWhenItDoesNot() {
        GuiViewport regular = GuiViewport.fit(960, 540, 1920, 1080);
        assertEquals(960, regular.width);
        assertEquals(540, regular.height);
        GuiViewport fitted = GuiViewport.fit(640, 360, 1920, 1080);
        assertEquals(960, fitted.width);
        assertEquals(540, fitted.height);
    }

    @Test
    void aNarrowOrShortPhysicalWindowFitsAllControlsAndUsesTheSameMouseGridAsVanilla() {
        for (int[] size : new int[][] { { 640, 480 }, { 801, 301 }, { 319, 239 } }) {
            GuiViewport fitted = GuiViewport.fit(size[0], size[1], size[0], size[1]);
            assertTrue(fitted.width >= GuiViewport.MIN_WIDTH);
            assertTrue(fitted.height >= GuiViewport.MIN_HEIGHT);
            int x = size[0] / 2, y = size[1] / 2;
            assertEquals(x * fitted.width / size[0], fitted.mouseX(x, size[0]));
            assertEquals(fitted.height - 1 - y * fitted.height / size[1], fitted.mouseY(y, size[1]));
        }
    }
}
