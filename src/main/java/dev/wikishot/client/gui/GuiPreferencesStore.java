package dev.wikishot.client.gui;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.wikishot.WikiShot;

/** Persists navigation-only GUI preferences; output dimensions and other costly settings are deliberately excluded. */
final class GuiPreferencesStore {

    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_RECENT_PER_MODULE = 12;
    private final GuiConfigFile file;
    private final Map<String, String> selectedSubjects = new HashMap<>();
    private final Map<String, List<String>> recentSubjects = new HashMap<>();
    private String lastModuleId = "";
    private boolean debugOpen;
    private String imageFormat = "";
    private Boolean fastStructureWebp;
    private JsonObject lastSaved;

    GuiPreferencesStore(File minecraftDirectory) {
        file = new GuiConfigFile(minecraftDirectory, "gui-preferences.json", SCHEMA_VERSION);
        load();
        lastSaved = toJson();
    }

    String lastModuleId() {
        return lastModuleId;
    }

    String selectedSubject(String moduleId) {
        String value = selectedSubjects.get(moduleId);
        return value == null ? "" : value;
    }

    List<String> recentSubjects(String moduleId) {
        List<String> values = recentSubjects.get(moduleId);
        return values == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<>(values));
    }

    boolean debugOpen() {
        return debugOpen;
    }

    /** The extension of the picture format chosen last; empty before one was chosen. */
    String imageFormat() {
        return imageFormat;
    }

    void setImageFormat(String value) {
        imageFormat = value == null ? "" : value;
    }

    Boolean fastStructureWebp() {
        return fastStructureWebp;
    }

    void setFastStructureWebp(boolean fast) {
        fastStructureWebp = fast;
    }

    void observe(String moduleId, String subjectId) {
        if (moduleId == null || moduleId.trim()
            .isEmpty()) return;
        lastModuleId = moduleId;
        if (subjectId == null || subjectId.trim()
            .isEmpty()) return;
        selectedSubjects.put(moduleId, subjectId);
        List<String> recent = recentSubjects.computeIfAbsent(moduleId, ignored -> new ArrayList<>());
        if (!recent.isEmpty() && recent.get(0)
            .equals(subjectId)) return;
        recent.remove(subjectId);
        recent.add(0, subjectId);
        while (recent.size() > MAX_RECENT_PER_MODULE) recent.remove(recent.size() - 1);
    }

    void setDebugOpen(boolean value) {
        debugOpen = value;
    }

    void save() throws IOException {
        // Closing the screen is an automatic save, including when a newer file was opened for navigation only.
        if (file.isReadOnly()) return;
        JsonObject root = toJson();
        if (root.equals(lastSaved)) return;
        file.write(root);
        lastSaved = root;
        WikiShot.LOG.info("Saved WikiShot GUI navigation preferences to {}", file.path);
    }

    private JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        root.addProperty("lastModuleId", lastModuleId);
        root.addProperty("debugOpen", debugOpen);
        root.addProperty("imageFormat", imageFormat);
        if (fastStructureWebp != null) root.addProperty("fastStructureWebp", fastStructureWebp);
        JsonObject selected = new JsonObject();
        for (Map.Entry<String, String> entry : selectedSubjects.entrySet()) {
            selected.addProperty(entry.getKey(), entry.getValue());
        }
        root.add("selectedSubjects", selected);
        JsonObject recent = new JsonObject();
        for (Map.Entry<String, List<String>> entry : recentSubjects.entrySet()) {
            JsonArray values = new JsonArray();
            for (String id : entry.getValue()) values.add(new JsonPrimitive(id));
            recent.add(entry.getKey(), values);
        }
        root.add("recentSubjects", recent);
        return root;
    }

    private void load() {
        JsonObject root = file.read();
        if (root == null) return;
        lastModuleId = stringValue(root.get("lastModuleId"));
        debugOpen = Boolean.TRUE.equals(booleanValue(root.get("debugOpen")));
        imageFormat = stringValue(root.get("imageFormat"));
        fastStructureWebp = booleanValue(root.get("fastStructureWebp"));
        JsonObject selected = optionalObject(root, "selectedSubjects");
        if (selected != null) {
            for (Map.Entry<String, JsonElement> entry : selected.entrySet()) {
                String value = stringValue(entry.getValue());
                if (entry.getKey()
                    .trim()
                    .isEmpty()
                    || value.trim()
                        .isEmpty())
                    file.preserveOriginal();
                else selectedSubjects.put(entry.getKey(), value);
            }
        }
        JsonObject recent = optionalObject(root, "recentSubjects");
        if (recent != null) loadRecent(recent);
        WikiShot.LOG.info("Loaded WikiShot GUI navigation preferences from {}", file.path);
    }

    private void loadRecent(JsonObject root) {
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (entry.getKey()
                .trim()
                .isEmpty()
                || !entry.getValue()
                    .isJsonArray()) {
                file.preserveOriginal();
                continue;
            }
            List<String> values = new ArrayList<>();
            JsonArray stored = entry.getValue()
                .getAsJsonArray();
            for (JsonElement element : stored) {
                String id = stringValue(element);
                if (!id.trim()
                    .isEmpty() && !values.contains(id)) values.add(id);
                if (values.size() >= MAX_RECENT_PER_MODULE) break;
            }
            if (stored.size() != values.size()) file.preserveOriginal();
            if (!values.isEmpty()) recentSubjects.put(entry.getKey(), values);
        }
    }

    private JsonObject optionalObject(JsonObject root, String key) {
        JsonElement value = root.get(key);
        if (value == null) return null;
        if (value.isJsonObject()) return value.getAsJsonObject();
        file.preserveOriginal();
        return null;
    }

    private String stringValue(JsonElement value) {
        if (value == null) return "";
        if (value.isJsonPrimitive()) return value.getAsString();
        file.preserveOriginal();
        return "";
    }

    private Boolean booleanValue(JsonElement value) {
        if (value == null) return null;
        String text = stringValue(value);
        if ("true".equalsIgnoreCase(text)) return true;
        if ("false".equalsIgnoreCase(text)) return false;
        file.preserveOriginal();
        return null;
    }
}
