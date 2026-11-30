package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Allocates stable, date-grouped export paths without overwriting an earlier PNG. */
public final class ExportPathResolver {

    private static final int MAX_COLLISION_SUFFIX = 9999;

    private ExportPathResolver() {}

    public static File allocatePng(File minecraftDirectory, String moduleId, String fileStem, Date date)
        throws IOException {
        return allocate(minecraftDirectory, moduleId, fileStem, "png", date);
    }

    public static File allocate(File minecraftDirectory, String moduleId, String fileStem, String extension, Date date)
        throws IOException {
        if (minecraftDirectory == null || date == null) {
            throw new IllegalArgumentException("Minecraft directory and export date are required");
        }
        File directory = new File(
            minecraftDirectory,
            "wikishot/exports/" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(date)
                + "/"
                + safeName(moduleId, "module"));
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create export directory: " + directory.getAbsolutePath());
        }
        String baseName = safeName(fileStem, "export");
        File preferred = new File(directory, baseName + "." + extension);
        if (!preferred.exists()) return preferred;
        for (int suffix = 2; suffix <= MAX_COLLISION_SUFFIX; suffix++) {
            File candidate = new File(directory, baseName + "-" + suffix + "." + extension);
            if (!candidate.exists()) return candidate;
        }
        throw new IOException("Too many exports with the same name in " + directory.getAbsolutePath());
    }

    public static File allocateBatchReport(File minecraftDirectory, Date date) throws IOException {
        if (minecraftDirectory == null || date == null) {
            throw new IllegalArgumentException("Minecraft directory and export date are required");
        }
        File directory = new File(
            minecraftDirectory,
            "wikishot/exports/" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(date));
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create export directory: " + directory.getAbsolutePath());
        }
        File preferred = new File(directory, "batch-report.json");
        if (!preferred.exists()) return preferred;
        for (int suffix = 2; suffix <= MAX_COLLISION_SUFFIX; suffix++) {
            File candidate = new File(directory, "batch-report-" + suffix + ".json");
            if (!candidate.exists()) return candidate;
        }
        throw new IOException("Too many batch reports in " + directory.getAbsolutePath());
    }

    private static String safeName(String value, String fallback) {
        if (value == null) return fallback;
        String safe = value.trim()
            .replaceAll("[^A-Za-z0-9._-]+", "-");
        return safe.isEmpty() ? fallback : safe;
    }
}
