package dev.wikishot.client.gui.contract;

import java.util.Locale;

/** What one export writes. */
public enum ExportFormat {

    /** A rendered picture of the subject. */
    PNG("png"),
    /** The same picture as lossless WebP: identical pixels in a smaller file. Needs a Java 11 or newer game. */
    WEBP("webp"),
    /**
     * A Lightning scene: the subject's blocks as baked geometry that the Wiki's 3D structure viewer can load. Only
     * block structures can be written this way, and it needs the Lightning mod.
     */
    LIGHTNING_SCENE("json");

    public final String extension;

    ExportFormat(String extension) {
        this.extension = extension;
    }

    public boolean isImage() {
        return this != LIGHTNING_SCENE;
    }

    /** The picture format a stored preference names; PNG when it names none. */
    public static ExportFormat imageFormat(String extension) {
        return extension != null && WEBP.extension.equals(extension.toLowerCase(Locale.ROOT)) ? WEBP : PNG;
    }
}
