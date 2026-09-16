package dev.wikishot.client.gui.contract;

public final class OutputSettings {

    public static final int MIN_DIMENSION = 16;
    public static final int MAX_DIMENSION = 8192;
    public static final long MAX_PIXELS = 16_777_216L;

    public final int width;
    public final int height;
    public final BackgroundSettings background;

    public OutputSettings(int width, int height, BackgroundSettings background) {
        if (width < MIN_DIMENSION || width > MAX_DIMENSION || height < MIN_DIMENSION || height > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                "Output dimensions must be between " + MIN_DIMENSION + " and " + MAX_DIMENSION);
        }
        if ((long) width * (long) height > MAX_PIXELS) {
            throw new IllegalArgumentException("Output pixel count exceeds the initial 16-megapixel safety limit");
        }
        if (background == null) throw new IllegalArgumentException("Background settings are required");
        this.width = width;
        this.height = height;
        this.background = background;
    }

    public double aspectRatio() {
        return (double) width / (double) height;
    }
}
