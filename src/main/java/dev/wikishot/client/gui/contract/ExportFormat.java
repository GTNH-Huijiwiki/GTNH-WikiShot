package dev.wikishot.client.gui.contract;

/** What one export writes. */
public enum ExportFormat {

    /** A rendered picture of the subject. */
    PNG("png"),
    /**
     * A Lightning scene: the subject's blocks as baked geometry that the Wiki's 3D structure viewer can load. Only
     * block structures can be written this way, and it needs the Lightning mod.
     */
    LIGHTNING_SCENE("json");

    public final String extension;

    ExportFormat(String extension) {
        this.extension = extension;
    }
}
