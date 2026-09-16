package dev.wikishot.client.gui.contract;

/** RGB settings are retained while transparent framebuffers clear to transparent black for clean edge pixels. */
public final class BackgroundSettings {

    public final int red;
    public final int green;
    public final int blue;
    public final boolean transparent;

    public BackgroundSettings(int red, int green, int blue, boolean transparent) {
        this.red = channel(red, "red");
        this.green = channel(green, "green");
        this.blue = channel(blue, "blue");
        this.transparent = transparent;
    }

    public static BackgroundSettings transparent() {
        return new BackgroundSettings(0, 0, 0, true);
    }

    public float clearRed() {
        return transparent ? 0.0F : red / 255.0F;
    }

    public float clearGreen() {
        return transparent ? 0.0F : green / 255.0F;
    }

    public float clearBlue() {
        return transparent ? 0.0F : blue / 255.0F;
    }

    public float clearAlpha() {
        return transparent ? 0.0F : 1.0F;
    }

    private static int channel(int value, String name) {
        if (value < 0 || value > 255) throw new IllegalArgumentException(name + " must be between 0 and 255");
        return value;
    }
}
