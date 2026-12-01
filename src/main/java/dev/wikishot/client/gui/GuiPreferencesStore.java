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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import dev.wikishot.WikiShot;

/** Persists navigation-only GUI preferences; output dimensions and other costly settings are deliberately excluded. */
final class GuiPreferencesStore {

    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_RECENT_PER_MODULE = 12;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();

    private final File file;
    private final Map<String, String> selectedSubjects = new HashMap<>();
    private final Map<String, List<String>> recentSubjects = new HashMap<>();
    private String lastModuleId = "";
    private boolean debugOpen;
    private String imageFormat = "";
    private Boolean fastStructureWebp;

    GuiPreferencesStore(File minecraftDirectory) {
        file = new File(new File(minecraftDirectory, "config/wikishot"), "gui-preferences.json");
        load();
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
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create GUI preference directory: " + parent.getAbsolutePath());
        }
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

        File temporary = new File(parent, file.getName() + ".tmp");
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
        WikiShot.LOG.info("Saved WikiShot GUI navigation preferences to {}", file.getAbsolutePath());
    }

    private void load() {
        if (!file.isFile()) return;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            JsonObject root = new JsonParser().parse(reader)
                .getAsJsonObject();
            int schema = root.get("schemaVersion")
                .getAsInt();
            if (schema != SCHEMA_VERSION) throw new IOException("Unsupported GUI preference schema: " + schema);
            lastModuleId = optionalString(root, "lastModuleId");
            debugOpen = root.has("debugOpen") && root.get("debugOpen")
                .getAsBoolean();
            imageFormat = optionalString(root, "imageFormat");
            if (root.has("fastStructureWebp")) fastStructureWebp = root.get("fastStructureWebp")
                .getAsBoolean();
            JsonObject selected = root.getAsJsonObject("selectedSubjects");
            if (selected != null) {
                for (Map.Entry<String, JsonElement> entry : selected.entrySet()) {
                    String value = entry.getValue()
                        .getAsString();
                    if (!entry.getKey()
                        .trim()
                        .isEmpty()
                        && !value.trim()
                            .isEmpty())
                        selectedSubjects.put(entry.getKey(), value);
                }
            }
            JsonObject recent = root.getAsJsonObject("recentSubjects");
            if (recent != null) loadRecent(recent);
            WikiShot.LOG.info("Loaded WikiShot GUI navigation preferences from {}", file.getAbsolutePath());
        } catch (Exception failure) {
            lastModuleId = "";
            debugOpen = false;
            imageFormat = "";
            fastStructureWebp = null;
            selectedSubjects.clear();
            recentSubjects.clear();
            WikiShot.LOG.warn("Cannot load WikiShot GUI preferences; using safe defaults: {}", file, failure);
        }
    }

    private void loadRecent(JsonObject root) {
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (!entry.getValue()
                .isJsonArray()) continue;
            List<String> values = new ArrayList<>();
            for (JsonElement element : entry.getValue()
                .getAsJsonArray()) {
                String id = element.getAsString();
                if (!id.trim()
                    .isEmpty() && !values.contains(id)) values.add(id);
                if (values.size() >= MAX_RECENT_PER_MODULE) break;
            }
            if (!values.isEmpty()) recentSubjects.put(entry.getKey(), values);
        }
    }

    private static String optionalString(JsonObject object, String key) {
        return object.has(key) ? object.get(key)
            .getAsString() : "";
    }
}
