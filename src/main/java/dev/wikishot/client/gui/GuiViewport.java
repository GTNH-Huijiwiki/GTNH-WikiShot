package dev.wikishot.client.gui;

/** Size of WikiShot's controls in GUI units. Keep whole device pixels per unit whenever the window allows it. */
final class GuiViewport {

    // Leaves room for the subject browser, the fixed-width camera rows and a usable parameter slider.
    static final int MIN_WIDTH = 800;
    // Above the fixed controls, the preview still has room for the image and its status line.
    static final int MIN_HEIGHT = 360;

    final int width;
    final int height;

    private GuiViewport(int width, int height) {
        this.width = width;
        this.height = height;
    }

    static GuiViewport fit(int guiWidth, int guiHeight, int displayWidth, int displayHeight) {
        if (guiWidth >= MIN_WIDTH && guiHeight >= MIN_HEIGHT) return new GuiViewport(guiWidth, guiHeight);
        double scale = Math.min((double) displayWidth / MIN_WIDTH, (double) displayHeight / MIN_HEIGHT);
        if (scale >= 1.0) scale = Math.floor(scale);
        return new GuiViewport((int) Math.ceil(displayWidth / scale), (int) Math.ceil(displayHeight / scale));
    }

    // LWJGL reports physical pixels from the bottom left. Match GuiScreen.handleMouseInput's rounding.
    int mouseX(int raw, int displayWidth) {
        return (int) ((long) raw * width / displayWidth);
    }

    int mouseY(int raw, int displayHeight) {
        return height - 1 - (int) ((long) raw * height / displayHeight);
    }
}
