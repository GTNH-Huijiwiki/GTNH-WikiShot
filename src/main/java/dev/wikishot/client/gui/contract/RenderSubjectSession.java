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

    /** Draws a live preview or its framing probe. An immutable scene can retain camera-independent geometry here. */
    default void renderPreview() throws Exception {
        render();
    }

    /** Optional read-only technical details for the GUI debug drawer. */
    default List<String> debugLines() {
        return Collections.emptyList();
    }

    /**
     * The block data behind this subject, or {@code null} when it is not a block structure.
     *
     * <p>
     * Like {@link #render()}, this must be called on the render thread, and the result is only valid while the
     * session is open.
     * </p>
     */
    default StructureCapture structureCapture() {
        return null;
    }

    @Override
    void close();
}
