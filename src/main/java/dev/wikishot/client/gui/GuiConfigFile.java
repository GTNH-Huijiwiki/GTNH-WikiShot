package dev.wikishot.client.gui;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.wikishot.WikiShot;

/** Shared read and replacement rules for the GUI's versioned JSON files. */
final class GuiConfigFile {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();

    final Path path;
    private final int supportedSchema;
    private byte[] original;
    private boolean needsBackup;
    private String readOnlyReason;

    GuiConfigFile(File minecraftDirectory, String name, int supportedSchema) {
        path = minecraftDirectory.toPath()
            .resolve("config/wikishot")
            .resolve(name);
        this.supportedSchema = supportedSchema;
    }

    JsonObject read() {
        try {
            original = readBytes();
        } catch (IOException failure) {
            readOnlyReason = "Cannot read " + path + ". Reopen WikiShot after restoring access.";
            WikiShot.LOG.warn(readOnlyReason, failure);
            return null;
        }
        if (original == null) return null;
        try {
            String json = StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(original))
                .toString();
            JsonObject root = new JsonParser().parse(json)
                .getAsJsonObject();
            BigDecimal version = root.get("schemaVersion")
                .getAsBigDecimal()
                .stripTrailingZeros();
            if (version.scale() > 0 || version.signum() <= 0
                || version.compareTo(BigDecimal.valueOf(supportedSchema)) > 0) {
                readOnlyReason = "Unsupported schema " + version
                    + " in "
                    + path
                    + ". Use a compatible WikiShot version.";
                WikiShot.LOG.warn(readOnlyReason);
                return null;
            }
            return root;
        } catch (CharacterCodingException | RuntimeException failure) {
            preserveOriginal();
            WikiShot.LOG
                .warn("Cannot parse WikiShot configuration {}; keeping the original for recovery", path, failure);
            return null;
        }
    }

    /** The decoder skipped data. Keep the exact input bytes before publishing a repaired document. */
    void preserveOriginal() {
        needsBackup = true;
    }

    boolean isReadOnly() {
        return readOnlyReason != null;
    }

    void requireWritable() throws IOException {
        if (isReadOnly()) throw new IOException(readOnlyReason);
    }

    void write(JsonObject root) throws IOException {
        requireWritable();
        byte[] next = GSON.toJson(root)
            .getBytes(StandardCharsets.UTF_8);
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), path.getFileName() + ".", ".tmp");
        try {
            Files.write(temporary, next);
            if (!Arrays.equals(original, readBytes())) {
                throw new IOException("Configuration changed on disk. Reopen WikiShot before saving " + path);
            }
            if (needsBackup) backup();
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            original = next;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private byte[] readBytes() throws IOException {
        try {
            return Files.readAllBytes(path);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    private void backup() throws IOException {
        Path backup = Files.createTempFile(path.getParent(), path.getFileName() + ".", ".bak");
        try {
            Files.write(backup, original);
        } catch (IOException failure) {
            Files.deleteIfExists(backup);
            throw failure;
        }
        needsBackup = false;
        WikiShot.LOG.warn("Kept the original WikiShot configuration at {}", backup);
    }
}
