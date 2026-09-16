package dev.wikishot.client.gui.contract;

public final class CameraPreset {

    public final String id;
    public final String moduleId;
    public final String name;
    public final Source source;
    public final CameraInteractionState camera;

    public CameraPreset(String id, String moduleId, String name, Source source, CameraInteractionState camera) {
        this.id = Contracts.requireIdentifier(id, "camera preset id");
        this.moduleId = Contracts.requireIdentifier(moduleId, "camera preset module id");
        this.name = Contracts.requireText(name, "camera preset name");
        if (source == null) throw new IllegalArgumentException("Camera preset source is required");
        if (camera == null) throw new IllegalArgumentException("Camera preset state is required");
        this.source = source;
        this.camera = camera;
    }

    public boolean isEditable() {
        return source == Source.USER;
    }

    public enum Source {
        BUILT_IN,
        USER
    }
}
