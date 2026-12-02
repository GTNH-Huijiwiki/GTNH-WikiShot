package dev.wikishot.client.render;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import dev.wikishot.WikiShot;

/** Persistent GPU-only target. It never performs CPU readback and owns its framebuffer until closed. */
public final class PreviewRenderTarget implements AutoCloseable {

    private Framebuffer framebuffer;
    private int width;
    private int height;
    private boolean valid;

    public long render(int width, int height, float clearRed, float clearGreen, float clearBlue, float clearAlpha,
        CameraState camera, RenderCallback callback, String moduleId, String subjectId, long revision)
        throws Exception {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Preview size must be positive");
        if (camera == null || callback == null) throw new IllegalArgumentException("Camera and callback are required");
        long started = System.nanoTime();
        RenderStateGuard guard = new RenderStateGuard();
        valid = false;
        try {
            drainPreviousGlErrors();
            guard.prepareFramebuffer();
            ensureSize(width, height);
            framebuffer.setFramebufferColor(clearRed, clearGreen, clearBlue, clearAlpha);
            framebuffer.bindFramebuffer(true);
            framebuffer.framebufferClear();
            framebuffer.bindFramebuffer(true);
            verifyFramebuffer(moduleId, subjectId, revision);
            OffscreenRenderer.applyCamera(camera, width, height);
            // The preview is its own framebuffer and its own path to callback.render(), so it needs the same
            // alpha protection the export path has; the preview is what the user judges the picture by.
            try (AlphaMatteGuard ignored = AlphaMatteGuard.install()) {
                callback.render();
            }
            verifyNoGlError("preview-callback");
        } finally {
            guard.close();
        }
        verifyNoGlError("preview-state-restore");
        valid = true;
        return System.nanoTime() - started;
    }

    public boolean isValid() {
        return valid && framebuffer != null;
    }

    public int textureId() {
        return framebuffer == null ? 0 : framebuffer.framebufferTexture;
    }

    public int textureWidth() {
        return framebuffer == null ? 0 : framebuffer.framebufferTextureWidth;
    }

    public int textureHeight() {
        return framebuffer == null ? 0 : framebuffer.framebufferTextureHeight;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    @Override
    public void close() {
        valid = false;
        if (framebuffer == null) return;
        RenderStateGuard guard = new RenderStateGuard();
        try {
            WikiShot.LOG.info(
                "Preview target released: fbo={}, texture={}, size={}x{}",
                framebuffer.framebufferObject,
                framebuffer.framebufferTexture,
                width,
                height);
            framebuffer.deleteFramebuffer();
            framebuffer = null;
            width = 0;
            height = 0;
        } finally {
            guard.close();
        }
    }

    private void ensureSize(int requestedWidth, int requestedHeight) {
        if (framebuffer != null && width == requestedWidth && height == requestedHeight) return;
        if (framebuffer != null) {
            framebuffer.deleteFramebuffer();
            framebuffer = null;
            width = height = 0;
        }
        framebuffer = new Framebuffer(requestedWidth, requestedHeight, true);
        width = requestedWidth;
        height = requestedHeight;
        WikiShot.LOG.info(
            "Preview target allocated: fbo={}, texture={}, size={}x{}, textureSize={}x{}",
            framebuffer.framebufferObject,
            framebuffer.framebufferTexture,
            width,
            height,
            framebuffer.framebufferTextureWidth,
            framebuffer.framebufferTextureHeight);
    }

    private void verifyFramebuffer(String moduleId, String subjectId, long revision) {
        int bound = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int status = OpenGlHelper.func_153167_i(OpenGlHelper.field_153198_e);
        if (bound != framebuffer.framebufferObject || status != OpenGlHelper.field_153202_i) {
            throw new IllegalStateException(
                "Preview framebuffer invalid: expected=" + framebuffer.framebufferObject
                    + ", bound="
                    + bound
                    + ", status=0x"
                    + Integer.toHexString(status)
                    + ", module="
                    + moduleId
                    + ", subject="
                    + subjectId
                    + ", revision="
                    + revision);
        }
    }

    private static void verifyNoGlError(String stage) {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) {
            throw new IllegalStateException("OpenGL error after " + stage + ": 0x" + Integer.toHexString(error));
        }
    }

    private static void drainPreviousGlErrors() {
        int count = 0;
        while (count < 16 && GL11.glGetError() != GL11.GL_NO_ERROR) count++;
        if (count > 0) WikiShot.LOG.debug("Discarded {} pre-existing OpenGL error(s) before preview", count);
    }
}
