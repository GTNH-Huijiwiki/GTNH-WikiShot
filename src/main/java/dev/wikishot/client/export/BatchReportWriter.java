package dev.wikishot.client.export;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;

/** Writes a durable, human-readable summary for one batch run. */
final class BatchReportWriter {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();

    private BatchReportWriter() {}

    static File write(File minecraftDirectory, String batchId, String outcome, Date startedAt, Date finishedAt,
        List<BatchExportJob> jobs) throws IOException {
        File output = ExportPathResolver.allocateBatchReport(minecraftDirectory, finishedAt);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("batchId", batchId);
        root.addProperty("outcome", outcome);
        root.addProperty("startedAt", timestamp(startedAt));
        root.addProperty("finishedAt", timestamp(finishedAt));

        int succeeded = 0;
        int failed = 0;
        int waiting = 0;
        JsonArray entries = new JsonArray();
        for (BatchExportJob job : jobs) {
            switch (job.state()) {
                case SUCCEEDED -> succeeded++;
                case FAILED -> failed++;
                default -> waiting++;
            }
            entries.add(job(job));
        }
        JsonObject summary = new JsonObject();
        summary.addProperty("total", jobs.size());
        summary.addProperty("succeeded", succeeded);
        summary.addProperty("failed", failed);
        summary.addProperty("waiting", waiting);
        root.add("summary", summary);
        root.add("jobs", entries);

        File temporary = new File(output.getParentFile(), output.getName() + ".tmp");
        try (BufferedWriter writer = new BufferedWriter(
            new OutputStreamWriter(new FileOutputStream(temporary), StandardCharsets.UTF_8))) {
            GSON.toJson(root, writer);
        }
        try {
            Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary.toPath(), output.toPath());
        }
        return output;
    }

    private static JsonObject job(BatchExportJob job) {
        JsonObject json = new JsonObject();
        json.addProperty("jobId", job.id);
        json.addProperty("source", job.source.name());
        json.addProperty(
            "state",
            job.state()
                .name());
        json.addProperty("moduleId", job.request.moduleId);
        json.addProperty("format", job.request.format.name());
        json.addProperty("subjectId", job.request.subjectId);
        json.addProperty("displayName", job.displayName);
        json.addProperty("elapsedMillis", job.elapsedNanos() / 1_000_000L);
        if (job.output() != null) json.addProperty(
            "output",
            job.output()
                .getAbsolutePath());
        if (!job.error()
            .isEmpty()) json.addProperty("error", job.error());
        if (!job.request.subjectParameters.isEmpty()) {
            JsonObject parametersJson = new JsonObject();
            for (java.util.Map.Entry<String, String> entry : job.request.subjectParameters.entrySet()) {
                parametersJson.addProperty(entry.getKey(), entry.getValue());
            }
            json.add("subjectParameters", parametersJson);
        }

        CameraInteractionState camera = job.request.camera;
        JsonObject cameraJson = new JsonObject();
        cameraJson.addProperty("projection", camera.projection.name());
        cameraJson.addProperty("azimuth", camera.azimuth);
        cameraJson.addProperty("elevation", camera.elevation);
        cameraJson.addProperty("roll", camera.roll);
        cameraJson.addProperty("scale", camera.orthographicScale);
        cameraJson.addProperty("distanceScale", camera.perspectiveDistanceScale);
        cameraJson.addProperty("fieldOfView", camera.fieldOfView);
        cameraJson.addProperty("targetOffsetX", camera.targetOffsetX);
        cameraJson.addProperty("targetOffsetY", camera.targetOffsetY);
        cameraJson.addProperty("targetOffsetZ", camera.targetOffsetZ);
        cameraJson.addProperty("screenOffsetX", camera.screenOffsetX);
        cameraJson.addProperty("screenOffsetY", camera.screenOffsetY);
        json.add("camera", cameraJson);

        JsonObject outputJson = new JsonObject();
        outputJson.addProperty("width", job.request.output.width);
        outputJson.addProperty("height", job.request.output.height);
        outputJson.addProperty("fastStructureWebp", job.request.output.fastStructureWebp);
        BackgroundSettings background = job.request.output.background;
        outputJson.addProperty("red", background.red);
        outputJson.addProperty("green", background.green);
        outputJson.addProperty("blue", background.blue);
        outputJson.addProperty("transparent", background.transparent);
        json.add("outputSettings", outputJson);
        return json;
    }

    private static String timestamp(Date value) {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT).format(value);
    }
}
