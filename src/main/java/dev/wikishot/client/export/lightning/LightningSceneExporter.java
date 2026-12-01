package dev.wikishot.client.export.lightning;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import dev.wikishot.client.gui.contract.CaptureEnvironment;
import dev.wikishot.client.gui.contract.StructureCapture;

/** Writes one block structure as a Lightning scene file. */
public final class LightningSceneExporter {

    /** A captured, not yet written scene, with what the bake reported about it. */
    public static final class Report {

        public final int cellsWithBlock;
        public final int bakedCells;
        public final int placeholderCells;
        public final int lostCells;
        /** Part cells that draw nothing in game and were written as air; see {@link InvisiblePartCells}. */
        public final int invisiblePartCells;
        private final JsonObject document;

        private Report(JsonObject document, JsonObject stats, int invisiblePartCells) {
            this.document = document;
            this.invisiblePartCells = invisiblePartCells;
            this.cellsWithBlock = count(stats, "cellsWithBlock");
            this.bakedCells = count(stats, "bakedCells");
            this.placeholderCells = count(stats, "placeholderCells") - invisiblePartCells;
            this.lostCells = count(stats, "lostCells");
        }

        public String summary() {
            return "cells=" + cellsWithBlock
                + ", baked="
                + bakedCells
                + ", placeholders="
                + placeholderCells
                + ", lost="
                + lostCells
                + (invisiblePartCells > 0 ? ", invisibleParts=" + invisiblePartCells : "");
        }

        private static int count(JsonObject stats, String key) {
            return stats != null && stats.has(key) ? stats.get(key)
                .getAsInt() : 0;
        }
    }

    private LightningSceneExporter() {}

    /**
     * Scans and bakes a structure. Nothing is written yet, so a structure that produced no geometry leaves no file
     * and takes no name. Must run on the client render thread.
     */
    public static Report capture(StructureCapture capture, String structureId, String label) throws Exception {
        LightningBridge bridge = LightningBridge.resolve();
        if (bridge == null) {
            throw new IllegalStateException(
                "Lightning scene export is unavailable: " + LightningBridge.unavailableReason());
        }
        JsonObject scene = bridge.scan(
            capture.world,
            capture.minimumX,
            capture.minimumY,
            capture.minimumZ,
            capture.maximumX,
            capture.maximumY,
            capture.maximumZ,
            structureId);
        scene.addProperty("label", label);
        // The scan records which save a frame came from, so a later bake can refuse a different world. This
        // structure never was in a save, and it is baked from the very world it was scanned from.
        scene.remove("captureWorld");
        try (CaptureEnvironment environment = capture.enterEnvironment()) {
            bridge.bake(scene, capture.world);
        }
        int invisible = InvisiblePartCells.clear(scene);
        JsonObject stats = scene.getAsJsonObject("captureStats");
        Report report = new Report(scene, stats, invisible);
        if (invisible > 0 && stats != null) {
            // Keep the file's own accounting true: these cells are now declared empty rather than placeholders.
            stats.addProperty("placeholderCells", report.placeholderCells);
            stats.addProperty("declaredEmptyCells", Report.count(stats, "declaredEmptyCells") + invisible);
        }
        if (report.bakedCells <= 0) {
            throw new IOException("Lightning captured no geometry (" + report.summary() + ")");
        }
        return report;
    }

    /**
     * Writes the captured scene in the envelope form the Wiki's {@code Data:Structures} pages hold.
     *
     * @param initialView the camera the viewer opens with, from {@link ViewerCamera}
     */
    public static void write(Report report, JsonObject initialView, File output) throws Exception {
        File temporary = new File(output.getParentFile(), output.getName() + ".tmp");
        boolean moved = false;
        try {
            try (Writer writer = new OutputStreamWriter(
                Files.newOutputStream(temporary.toPath()),
                StandardCharsets.UTF_8)) {
                write(report, initialView, writer);
            }
            Files.move(temporary.toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            moved = true;
        } finally {
            if (!moved && temporary.exists()) temporary.delete();
        }
    }

    /** Writes directly to a main file already reserved by the export service. */
    public static void write(Report report, JsonObject initialView, Writer output) throws Exception {
        LightningBridge bridge = LightningBridge.resolve();
        if (bridge == null) throw new IllegalStateException(LightningBridge.unavailableReason());
        JsonObject envelope = bridge.envelope(report.document);
        FrameDocument.apply(envelope, initialView);
        new Gson().toJson(envelope, output);
    }
}
