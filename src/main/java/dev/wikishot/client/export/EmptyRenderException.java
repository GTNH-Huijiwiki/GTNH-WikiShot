package dev.wikishot.client.export;

import java.io.IOException;

/**
 * Thrown when a rendered frame contains no visible pixel at all, so the PNG it would produce is entirely
 * transparent.
 *
 * <p>
 * The condition is a property of the frame rather than of the file system: the render ran to completion, the
 * pixel readback succeeded, and the image has exactly the requested size. Every later check therefore passes,
 * which is why this one exists. It is a separate type from a generic {@link IOException} so the reason is
 * self-identifying in a batch report entry and greppable in a log, without the reader having to match on a
 * message string.
 * </p>
 */
final class EmptyRenderException extends IOException {

    private static final long serialVersionUID = 1L;

    EmptyRenderException(String message) {
        super(message);
    }
}
