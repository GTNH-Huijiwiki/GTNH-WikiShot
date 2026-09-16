package dev.wikishot.client.gui.contract;

import java.util.Locale;

/**
 * A custom output background colour the user saved from the GUI.
 *
 * <p>
 * Transparent, black and white are not presets: they are constants of {@link BackgroundSettings}, so only colours
 * the user actually added are stored here. {@code id} is a stable identifier so a colour keeps its identity and its
 * position in the list even after another colour is deleted.
 * </p>
 *
 * <p>
 * A custom colour is always opaque. Transparency stays what it always was - a property of the built-in transparent
 * background - so a custom colour can never silently change whether a PNG keeps its alpha channel.
 * </p>
 */
public final class BackgroundColorPreset {

    public final String id;
    public final String name;
    public final int red;
    public final int green;
    public final int blue;

    public BackgroundColorPreset(String id, String name, int red, int green, int blue) {
        this.id = Contracts.requireIdentifier(id, "background colour id");
        this.name = Contracts.requireText(name, "background colour name");
        this.red = channel(red, "red");
        this.green = channel(green, "green");
        this.blue = channel(blue, "blue");
    }

    /** Six upper-case hex digits: exactly what the GUI colour field shows and accepts. */
    public String hex() {
        return String.format(Locale.ROOT, "%02X%02X%02X", red, green, blue);
    }

    /** The opaque background this colour stands for. */
    public BackgroundSettings toBackground() {
        return new BackgroundSettings(red, green, blue, false);
    }

    public boolean matches(int red, int green, int blue) {
        return this.red == red && this.green == green && this.blue == blue;
    }

    private static int channel(int value, String name) {
        if (value < 0 || value > 255) throw new IllegalArgumentException(name + " must be between 0 and 255");
        return value;
    }
}
