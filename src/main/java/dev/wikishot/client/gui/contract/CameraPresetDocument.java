package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Serializable shape for config/wikishot/camera-presets.json. Persistence is implemented in GUI-4. */
public final class CameraPresetDocument {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public final int schemaVersion;
    public final List<CameraPreset> presets;

    public CameraPresetDocument(int schemaVersion, List<CameraPreset> presets) {
        if (schemaVersion <= 0) throw new IllegalArgumentException("Preset schema version must be positive");
        if (presets == null) throw new IllegalArgumentException("Preset list is required");
        List<CameraPreset> copy = new ArrayList<>(presets.size());
        for (CameraPreset preset : presets) {
            if (preset == null) throw new IllegalArgumentException("Preset list cannot contain null");
            if (preset.source != CameraPreset.Source.USER) {
                throw new IllegalArgumentException("Only user presets are persisted");
            }
            copy.add(preset);
        }
        this.schemaVersion = schemaVersion;
        this.presets = Collections.unmodifiableList(copy);
    }

    public static CameraPresetDocument empty() {
        return new CameraPresetDocument(CURRENT_SCHEMA_VERSION, Collections.emptyList());
    }
}
