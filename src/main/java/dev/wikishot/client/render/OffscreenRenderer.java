package dev.wikishot.client.render;

import java.nio.ByteBuffer;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import dev.wikishot.WikiShot;

/** Subject-neutral FBO, camera, callback, readback and state-restoration pipeline. */
public final class OffscreenRenderer {

    public Result render(OffscreenRenderRequest request, RenderCallback callback) throws Exception {
        long totalStarted = System.nanoTime();
        RenderStateGuard guard = new RenderStateGuard();
        Framebuffer framebuffer = null;
        int framebufferId = 0;
        int framebufferTexture = 0;
        long renderNanos;
        long readbackNanos;
        long conversionNanos;
        RenderedImage image;
        try {
            framebuffer = new Framebuffer(request.width, request.height, true);
            framebufferId = framebuffer.framebufferObject;
            framebufferTexture = framebuffer.framebufferTexture;
            framebuffer
                .setFramebufferColor(request.clearRed, request.clearGreen, request.clearBlue, request.clearAlpha);
            framebuffer.bindFramebuffer(true);
            framebuffer.framebufferClear();
            framebuffer.bindFramebuffer(true);
            verifyFramebuffer(framebuffer, request);
            applyCamera(request.camera, request.width, request.height);

            long renderStarted = System.nanoTime();
            // The alpha channel of this framebuffer is the exported PNG's transparency, and a third-party
            // renderer is free to overwrite it -- the beacon-beam idiom does. See AlphaMatteGuard.
            try (AlphaMatteGuard ignored = AlphaMatteGuard.install()) {
                callback.render();
            }
            verifyNoGlError(request, "render-callback");
            renderNanos = System.nanoTime() - renderStarted;

            long readbackStarted = System.nanoTime();
            ByteBuffer pixels = BufferUtils.createByteBuffer(request.width * request.height * 4);
            guard.preparePixelReadback();
            GL11.glReadPixels(0, 0, request.width, request.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            verifyNoGlError(request, "pixel-readback");
            readbackNanos = System.nanoTime() - readbackStarted;

            long conversionStarted = System.nanoTime();
            image = RenderedImage.fromRgba(pixels, request.width, request.height);
            conversionNanos = System.nanoTime() - conversionStarted;
        } finally {
            if (framebuffer != null) framebuffer.deleteFramebuffer();
            guard.close();
        }
        verifyNoGlError(request, "state-restore");
        return new Result(
            image,
            framebufferId,
            framebufferTexture,
            renderNanos,
            readbackNanos,
            conversionNanos,
            System.nanoTime() - totalStarted);
    }

    static void applyCamera(CameraState camera, int width, int height) {
        double aspect = (double) width / (double) height;
        GL11.glViewport(0, 0, width, height);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        if (camera.projection == CameraState.Projection.ORTHOGRAPHIC) {
            double halfWidth = camera.orthographicHalfHeight * aspect;
            double centerX = -2.0D * camera.screenOffsetX * halfWidth;
            double centerY = 2.0D * camera.screenOffsetY * camera.orthographicHalfHeight;
            GL11.glOrtho(
                centerX - halfWidth,
                centerX + halfWidth,
                centerY - camera.orthographicHalfHeight,
                centerY + camera.orthographicHalfHeight,
                camera.nearPlane,
                camera.farPlane);
        } else {
            double top = camera.nearPlane * Math.tan(Math.toRadians(camera.fieldOfView) * 0.5D);
            double right = top * aspect;
            double centerX = -2.0D * camera.screenOffsetX * right;
            double centerY = 2.0D * camera.screenOffsetY * top;
            GL11.glFrustum(
                centerX - right,
                centerX + right,
                centerY - top,
                centerY + top,
                camera.nearPlane,
                camera.farPlane);
        }
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glTranslated(0.0D, 0.0D, -camera.distance);
        GL11.glRotatef(camera.pitch, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(camera.yaw, 0.0F, 1.0F, 0.0F);
        GL11.glTranslated(-camera.targetX, -camera.targetY, -camera.targetZ);
    }

    private static void verifyFramebuffer(Framebuffer framebuffer, OffscreenRenderRequest request) {
        int bound = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int status = OpenGlHelper.func_153167_i(OpenGlHelper.field_153198_e);
        WikiShot.LOG.info(
            "[{}:{}] Pipeline FBO: expected={}, boundDraw={}, status=0x{}",
            request.logChannel,
            request.runId,
            framebuffer.framebufferObject,
            bound,
            Integer.toHexString(status));
        if (bound != framebuffer.framebufferObject) {
            throw new IllegalStateException(
                "Unexpected draw framebuffer: expected=" + framebuffer.framebufferObject + ", actual=" + bound);
        }
        if (status != OpenGlHelper.field_153202_i) {
            throw new IllegalStateException("Framebuffer is incomplete: 0x" + Integer.toHexString(status));
        }
    }

    private static void verifyNoGlError(OffscreenRenderRequest request, String stage) {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) {
            WikiShot.LOG.error(
                "[{}:{}] OpenGL error after {}: 0x{}",
                request.logChannel,
                request.runId,
                stage,
                Integer.toHexString(error));
            throw new IllegalStateException("OpenGL error after " + stage + ": 0x" + Integer.toHexString(error));
        }
    }

    public static final class Result {

        public final RenderedImage image;
        public final int framebufferId;
        public final int framebufferTexture;
        public final long renderNanos;
        public final long readbackNanos;
        public final long conversionNanos;
        public final long totalNanos;

        private Result(RenderedImage image, int framebufferId, int framebufferTexture, long renderNanos,
            long readbackNanos, long conversionNanos, long totalNanos) {
            this.image = image;
            this.framebufferId = framebufferId;
            this.framebufferTexture = framebufferTexture;
            this.renderNanos = renderNanos;
            this.readbackNanos = readbackNanos;
            this.conversionNanos = conversionNanos;
            this.totalNanos = totalNanos;
        }
    }
}
