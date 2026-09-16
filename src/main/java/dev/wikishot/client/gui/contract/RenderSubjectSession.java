package dev.wikishot.client.gui.contract;

import java.util.Collections;
import java.util.List;

import dev.wikishot.client.render.CameraState;

/** A single prepared subject. It owns subject resources but knows nothing about FBOs or image export. */
public interface RenderSubjectSession extends AutoCloseable {

    String subjectId();

    String rendererName();

    CameraState resolveCamera(CameraInteractionState camera, int width, int height);

    void render() throws Exception;

    /** Optional read-only technical details for the GUI debug drawer. */
    default List<String> debugLines() {
        return Collections.emptyList();
    }

    @Override
    void close();
}
