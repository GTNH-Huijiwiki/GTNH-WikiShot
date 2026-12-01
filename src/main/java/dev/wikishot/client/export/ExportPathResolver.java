package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Allocates numbered main files and publishes companions under the main file's exact stem. */
public final class ExportPathResolver {

    private static final int MAX_COLLISION_SUFFIX = 9999;

    private ExportPathResolver() {}

    public static File allocate(File minecraftDirectory, String moduleId, String fileStem, String extension, Date date)
        throws IOException {
        return mainPath(minecraftDirectory, moduleId, fileStem, extension, date, false);
    }

    static ReservedMain reserve(File minecraftDirectory, String moduleId, String fileStem, String extension, Date date)
        throws IOException {
        return new ReservedMain(mainPath(minecraftDirectory, moduleId, fileStem, extension, date, true));
    }

    private static File mainPath(File minecraftDirectory, String moduleId, String fileStem, String extension, Date date,
        boolean reserve) throws IOException {
        if (minecraftDirectory == null || date == null) {
            throw new IllegalArgumentException("Minecraft directory and export date are required");
        }
        File directory = new File(
            minecraftDirectory,
            "wikishot/exports/" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(date)
                + "/"
                + safeName(moduleId, "module"));
        Files.createDirectories(directory.toPath());
        String baseName = safeName(fileStem, "export");
        for (int suffix = 1; suffix <= MAX_COLLISION_SUFFIX; suffix++) {
            String stem = suffix == 1 ? baseName : baseName + "-" + suffix;
            File candidate = new File(directory, stem + "." + extension);
            if (reserve ? candidate.createNewFile() : !Files.exists(candidate.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return candidate;
            }
        }
        throw new IOException("Too many exports with the same name in " + directory.getAbsolutePath());
    }

    /** Owns a newly created file until its main content and required companions have been written. */
    static final class ReservedMain implements AutoCloseable {

        final File file;
        private boolean ownsFile = true;

        private ReservedMain(File file) {
            this.file = file;
        }

        void commit() {
            ownsFile = false;
        }

        @Override
        public void close() throws IOException {
            if (ownsFile) {
                Files.deleteIfExists(file.toPath());
                ownsFile = false;
            }
        }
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

    @FunctionalInterface
    interface CompanionWriter {

        void write(File temporaryFile) throws IOException;
    }

    /**
     * A scene owns its same-name cover, including when a previous picture already occupies that path. Encode or
     * copy the complete companion before replacing it, so a failed writer leaves the previous file intact.
     */
    static File writeCompanion(File main, String prefix, String suffix, CompanionWriter writer) throws IOException {
        File target = new File(main.getParentFile(), prefix + stem(main) + suffix);
        Path staged = Files.createTempFile(
            target.toPath()
                .toAbsolutePath()
                .getParent(),
            ".wikishot-",
            ".tmp");
        try {
            writer.write(staged.toFile());
            try {
                Files
                    .move(staged, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    static String stem(File file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private static String safeName(String value, String fallback) {
        if (value == null) return fallback;
        String safe = value.trim()
            .replaceAll("[^A-Za-z0-9._-]+", "-");
        return safe.isEmpty() ? fallback : safe;
    }
}
