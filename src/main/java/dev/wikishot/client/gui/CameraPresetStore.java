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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.CameraPresetDocument;
import dev.wikishot.client.render.CameraState;

/** UTF-8, schema-versioned user camera preset storage with best-effort recovery from bad entries. */
final class CameraPresetStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();
    private final File file;
    private final List<CameraPreset> presets = new ArrayList<>();

    CameraPresetStore(File minecraftDirectory) {
        file = new File(new File(minecraftDirectory, "config/wikishot"), "camera-presets.json");
        load();
    }

    List<CameraPreset> presetsFor(String moduleId) {
        List<CameraPreset> result = new ArrayList<>();
        for (CameraPreset preset : presets) {
            if (preset.moduleId.equals(moduleId)) result.add(preset);
        }
        return Collections.unmodifiableList(result);
    }

    CameraPreset create(String moduleId, String name, CameraInteractionState camera) throws IOException {
        requireUniqueName(moduleId, name, null);
        CameraPreset preset = new CameraPreset(
            java.util.UUID.randomUUID()
                .toString(),
            moduleId,
            name,
            CameraPreset.Source.USER,
            camera);
        presets.add(preset);
        try {
            save();
        } catch (IOException failure) {
            presets.remove(preset);
            throw failure;
        }
        return preset;
    }

    CameraPreset update(CameraPreset existing, String name, CameraInteractionState camera) throws IOException {
        if (existing == null || !existing.isEditable()) throw new IllegalArgumentException("User preset is required");
        requireUniqueName(existing.moduleId, name, existing.id);
        CameraPreset replacement = new CameraPreset(
            existing.id,
            existing.moduleId,
            name,
            CameraPreset.Source.USER,
            camera);
        int index = indexOf(existing.id);
        if (index < 0) throw new IllegalArgumentException("Preset no longer exists: " + existing.id);
        CameraPreset previous = presets.set(index, replacement);
        try {
            save();
        } catch (IOException failure) {
            presets.set(index, previous);
            throw failure;
        }
        return replacement;
    }

    void delete(CameraPreset preset) throws IOException {
        if (preset == null || !preset.isEditable()) throw new IllegalArgumentException("User preset is required");
        int index = indexOf(preset.id);
        if (index < 0) return;
        CameraPreset removed = presets.remove(index);
        try {
            save();
        } catch (IOException failure) {
            presets.add(index, removed);
            throw failure;
        }
    }

    private void load() {
        presets.clear();
        if (!file.isFile()) return;
        Set<String> ids = new HashSet<>();
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            JsonObject root = new JsonParser().parse(reader)
                .getAsJsonObject();
            int schema = root.get("schemaVersion")
                .getAsInt();
            if (schema <= 0 || schema > CameraPresetDocument.CURRENT_SCHEMA_VERSION) {
                throw new IOException("Unsupported camera preset schema: " + schema);
            }
            JsonArray entries = root.getAsJsonArray("presets");
            if (entries == null) return;
            int entryIndex = 0;
            for (JsonElement element : entries) {
                try {
                    CameraPreset preset = parsePreset(element.getAsJsonObject());
                    if (!ids.add(preset.id)) throw new IllegalArgumentException("Duplicate preset id " + preset.id);
                    presets.add(preset);
                } catch (RuntimeException badEntry) {
                    WikiShot.LOG.warn("Skipping invalid camera preset entry {} in {}", entryIndex, file, badEntry);
                }
                entryIndex++;
            }
            WikiShot.LOG.info("Loaded {} user camera preset(s) from {}", presets.size(), file.getAbsolutePath());
        } catch (Exception failure) {
            WikiShot.LOG.error("Failed to load camera presets from {}; using built-ins only", file, failure);
        }
    }

    private void save() throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create preset directory: " + parent.getAbsolutePath());
        }
        File temporary = new File(parent, file.getName() + ".tmp");
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", CameraPresetDocument.CURRENT_SCHEMA_VERSION);
        JsonArray entries = new JsonArray();
        for (CameraPreset preset : presets) entries.add(toJson(preset));
        root.add("presets", entries);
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
        WikiShot.LOG.info("Saved {} user camera preset(s) to {}", presets.size(), file.getAbsolutePath());
    }

    private void requireUniqueName(String moduleId, String name, String excludedId) {
        String normalized = requireName(name);
        for (CameraPreset preset : presets) {
            if (preset.moduleId.equals(moduleId) && !preset.id.equals(excludedId)
                && preset.name.equalsIgnoreCase(normalized)) {
                throw new IllegalArgumentException("Preset name already exists: " + normalized);
            }
        }
    }

    private int indexOf(String id) {
        for (int index = 0; index < presets.size(); index++) {
            if (presets.get(index).id.equals(id)) return index;
        }
        return -1;
    }

    private static String requireName(String name) {
        String normalized = name == null ? "" : name.trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException("Preset name is required");
        if (normalized.length() > 64) throw new IllegalArgumentException("Preset name is longer than 64 characters");
        return normalized;
    }

    private static CameraPreset parsePreset(JsonObject json) {
        String id = json.get("id")
            .getAsString();
        String moduleId = json.get("moduleId")
            .getAsString();
        String name = requireName(
            json.get("name")
                .getAsString());
        JsonObject camera = json.getAsJsonObject("camera");
        CameraInteractionState state = new CameraInteractionState(
            CameraState.Projection.valueOf(
                camera.get("projection")
                    .getAsString()),
            camera.get("azimuth")
                .getAsFloat(),
            camera.get("elevation")
                .getAsFloat(),
            optionalFloat(camera, "roll", 0.0F),
            camera.get("orthographicScale")
                .getAsDouble(),
            optionalDouble(camera, "perspectiveDistanceScale", 1.0D),
            optionalFloat(camera, "fieldOfView", 45.0F),
            optionalDouble(camera, "targetOffsetX", 0.0D),
            optionalDouble(camera, "targetOffsetY", 0.0D),
            optionalDouble(camera, "targetOffsetZ", 0.0D),
            optionalDouble(camera, "screenOffsetX", 0.0D),
            optionalDouble(camera, "screenOffsetY", 0.0D));
        return new CameraPreset(id, moduleId, name, CameraPreset.Source.USER, state);
    }

    private static JsonObject toJson(CameraPreset preset) {
        JsonObject json = new JsonObject();
        json.addProperty("id", preset.id);
        json.addProperty("moduleId", preset.moduleId);
        json.addProperty("name", preset.name);
        JsonObject camera = new JsonObject();
        camera.addProperty("projection", preset.camera.projection.name());
        camera.addProperty("azimuth", preset.camera.azimuth);
        camera.addProperty("elevation", preset.camera.elevation);
        camera.addProperty("roll", preset.camera.roll);
        camera.addProperty("orthographicScale", preset.camera.orthographicScale);
        camera.addProperty("perspectiveDistanceScale", preset.camera.perspectiveDistanceScale);
        camera.addProperty("fieldOfView", preset.camera.fieldOfView);
        camera.addProperty("targetOffsetX", preset.camera.targetOffsetX);
        camera.addProperty("targetOffsetY", preset.camera.targetOffsetY);
        camera.addProperty("targetOffsetZ", preset.camera.targetOffsetZ);
        camera.addProperty("screenOffsetX", preset.camera.screenOffsetX);
        camera.addProperty("screenOffsetY", preset.camera.screenOffsetY);
        json.add("camera", camera);
        return json;
    }

    private static float optionalFloat(JsonObject json, String key, float fallback) {
        return json.has(key) ? json.get(key)
            .getAsFloat() : fallback;
    }

    private static double optionalDouble(JsonObject json, String key, double fallback) {
        return json.has(key) ? json.get(key)
            .getAsDouble() : fallback;
    }
}
