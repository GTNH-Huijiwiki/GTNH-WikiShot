package dev.wikishot.client.gui;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.client.resources.I18n;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.BackgroundColorPreset;

/**
 * UTF-8, schema-versioned storage for the user's custom output background colours.
 *
 * <p>
 * The file is deliberately separate from {@code camera-presets.json} and from the GUI navigation preferences: a
 * camera preset is a viewing angle, a background colour is an output property, and the two have different lifetimes.
 * Keeping them apart also means a broken colour file can never cost the user their camera presets.
 * </p>
 *
 * <p>
 * Only custom colours are written - the built-in transparent, black and white backgrounds are constants of
 * {@link dev.wikishot.client.gui.contract.BackgroundSettings} and are recreated at runtime. A single bad entry, a
 * duplicated identifier or a file that grew past the capacity limit is skipped per item instead of failing the
 * whole file, so the GUI always opens with whatever could be read.
 * </p>
 */
final class BackgroundColorStore {

    /** Hard cap so a hand-edited or runaway file can never turn the dropdown into an unbounded list. */
    static final int MAX_CUSTOM_COLORS = 32;
    private static final int SCHEMA_VERSION = 1;
    /**
     * A hand-edited file can contain hundreds of broken entries. Logging every one of them would drown the log, so
     * after the first warning the store stays quiet for a few seconds and reports how many it swallowed.
     */
    private static final long WARNING_INTERVAL_MILLIS = 5000L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();

    private final File file;
    private final List<BackgroundColorPreset> colors = new ArrayList<>();
    private long lastWarningMillis;
    private int suppressedWarnings;

    BackgroundColorStore(File minecraftDirectory) {
        file = new File(new File(minecraftDirectory, "config/wikishot"), "background-colors.json");
        load();
    }

    /** The custom colours in stable file order. Never contains a built-in background. */
    List<BackgroundColorPreset> colors() {
        return Collections.unmodifiableList(new ArrayList<>(colors));
    }

    boolean isFull() {
        return colors.size() >= MAX_CUSTOM_COLORS;
    }

    int size() {
        return colors.size();
    }

    BackgroundColorPreset findByRgb(int red, int green, int blue) {
        for (BackgroundColorPreset color : colors) {
            if (color.matches(red, green, blue)) return color;
        }
        return null;
    }

    /**
     * Stores a colour the user typed in the hex field, naming it automatically.
     *
     * @return the stored colour; the existing entry when this RGB is already saved, so the list never duplicates
     */
    BackgroundColorPreset create(int red, int green, int blue) throws IOException {
        BackgroundColorPreset existing = findByRgb(red, green, blue);
        if (existing != null) return existing;
        if (isFull()) {
            throw new IllegalStateException("Custom background colour limit reached: " + MAX_CUSTOM_COLORS);
        }
        BackgroundColorPreset created = new BackgroundColorPreset(
            UUID.randomUUID()
                .toString(),
            nextName(),
            red,
            green,
            blue);
        colors.add(created);
        try {
            save();
        } catch (IOException failure) {
            colors.remove(created);
            throw failure;
        }
        return created;
    }

    void delete(BackgroundColorPreset color) throws IOException {
        if (color == null) throw new IllegalArgumentException("Background colour is required");
        int index = indexOf(color.id);
        if (index < 0) return;
        BackgroundColorPreset removed = colors.remove(index);
        try {
            save();
        } catch (IOException failure) {
            colors.add(index, removed);
            throw failure;
        }
    }

    /** "Custom 1", "Custom 2", ... skipping names that are already taken so a name stays unique after deletions. */
    private String nextName() {
        Set<String> used = new HashSet<>();
        for (BackgroundColorPreset color : colors) used.add(color.name);
        for (int index = 1; index <= MAX_CUSTOM_COLORS; index++) {
            String candidate = I18n.format("gui.wikishot.background.custom_name", Integer.valueOf(index));
            if (used.add(candidate)) return candidate;
        }
        return I18n.format("gui.wikishot.background.custom_name", Integer.valueOf(colors.size() + 1));
    }

    private int indexOf(String id) {
        for (int index = 0; index < colors.size(); index++) {
            if (colors.get(index).id.equals(id)) return index;
        }
        return -1;
    }

    private void load() {
        colors.clear();
        if (!file.isFile()) return;
        Set<String> ids = new HashSet<>();
        int skipped = 0;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            JsonObject root = new JsonParser().parse(reader)
                .getAsJsonObject();
            int schema = root.get("schemaVersion")
                .getAsInt();
            if (schema <= 0 || schema > SCHEMA_VERSION) {
                throw new IOException("Unsupported background colour schema: " + schema);
            }
            JsonArray entries = root.getAsJsonArray("colors");
            if (entries == null) return;
            int entryIndex = 0;
            for (JsonElement element : entries) {
                try {
                    BackgroundColorPreset color = parseColor(element.getAsJsonObject());
                    if (!ids.add(color.id)) throw new IllegalArgumentException("Duplicate colour id " + color.id);
                    if (findByRgb(color.red, color.green, color.blue) != null) {
                        throw new IllegalArgumentException("Duplicate colour " + color.hex());
                    }
                    if (isFull()) {
                        throw new IllegalStateException("Over the limit of " + MAX_CUSTOM_COLORS);
                    }
                    colors.add(color);
                } catch (RuntimeException badEntry) {
                    skipped++;
                    warnRateLimited(
                        "Skipping invalid custom background colour entry {} in {}",
                        entryIndex,
                        file,
                        badEntry);
                }
                entryIndex++;
            }
            WikiShot.LOG.info("Loaded {} custom background colour(s) from {}", colors.size(), file.getAbsolutePath());
        } catch (Exception failure) {
            WikiShot.LOG.error(
                "Failed to read custom background colours from {}; continuing with {} recovered entry/entries",
                file,
                colors.size(),
                failure);
        }
        if (skipped > 0) {
            WikiShot.LOG.warn("Skipped {} invalid custom background colour entry/entries in {}", skipped, file);
        }
    }

    private void save() throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create background colour directory: " + parent.getAbsolutePath());
        }
        File temporary = new File(parent, file.getName() + ".tmp");
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        JsonArray entries = new JsonArray();
        for (BackgroundColorPreset color : colors) entries.add(toJson(color));
        root.add("colors", entries);
        try (Writer writer = Files.newBufferedWriter(temporary.toPath(), StandardCharsets.UTF_8)) {
            GSON.toJson(root, writer);
        }
        try {
            Files.move(
                temporary.toPath(),
                file.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        WikiShot.LOG.info("Saved {} custom background colour(s) to {}", colors.size(), file.getAbsolutePath());
    }

    private void warnRateLimited(String format, Object... arguments) {
        long now = System.currentTimeMillis();
        if (now - lastWarningMillis < WARNING_INTERVAL_MILLIS) {
            suppressedWarnings++;
            return;
        }
        String suffix = suppressedWarnings == 0 ? "" : " (" + suppressedWarnings + " similar entry/entries suppressed)";
        WikiShot.LOG.warn(format + suffix, arguments);
        lastWarningMillis = now;
        suppressedWarnings = 0;
    }

    private static BackgroundColorPreset parseColor(JsonObject json) {
        return new BackgroundColorPreset(
            json.get("id")
                .getAsString(),
            json.get("name")
                .getAsString(),
            json.get("red")
                .getAsInt(),
            json.get("green")
                .getAsInt(),
            json.get("blue")
                .getAsInt());
    }

    private static JsonObject toJson(BackgroundColorPreset color) {
        JsonObject json = new JsonObject();
        json.addProperty("id", color.id);
        json.addProperty("name", color.name);
        json.addProperty("red", color.red);
        json.addProperty("green", color.green);
        json.addProperty("blue", color.blue);
        return json;
    }
}
