package dev.wikishot.client.render;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import dev.wikishot.WikiShot;

/** Subject-neutral FBO, camera, callback, readback and state-restoration pipeline. */
public final class OffscreenRenderer {

    public Result render(OffscreenRenderRequest request, RenderCallback callback) throws Exception {
        try (Frames frames = new Frames()) {
            return frames.render(request, callback);
        }
    }

    private static Result renderFrame(OffscreenRenderRequest request, RenderCallback callback, Frames frames,
        boolean convertImage) throws Exception {
        int renderWidth = Math.multiplyExact(request.width, request.samples);
        int renderHeight = Math.multiplyExact(request.height, request.samples);
        // Includes the direct buffer required if the GPU resolve is unavailable.
        Math.multiplyExact(Math.multiplyExact(renderWidth, renderHeight), Integer.BYTES);
        long totalStarted = System.nanoTime();
        RenderStateGuard guard = new RenderStateGuard();
        int previousRenderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        int previousUnpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        Framebuffer framebuffer = null;
        int framebufferId = 0;
        int framebufferTexture = 0;
        long renderNanos;
        long readbackNanos;
        long conversionNanos;
        RenderedImage image;
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            framebuffer = new Framebuffer(renderWidth, renderHeight, true);
            framebufferId = framebuffer.framebufferObject;
            framebufferTexture = framebuffer.framebufferTexture;
            framebuffer
                .setFramebufferColor(request.clearRed, request.clearGreen, request.clearBlue, request.clearAlpha);
            framebuffer.bindFramebuffer(true);
            framebuffer.framebufferClear();
            framebuffer.bindFramebuffer(true);
            verifyFramebuffer(framebuffer, request);
            applyCamera(request.camera, renderWidth, renderHeight);

            long renderStarted = System.nanoTime();
            // The alpha channel of this framebuffer is the exported PNG's transparency, and a third-party
            // renderer is free to overwrite it -- the beacon-beam idiom does. See AlphaMatteGuard.
            try (AlphaMatteGuard ignored = AlphaMatteGuard.install()) {
                callback.render();
            }
            verifyNoGlError(request, "render-callback");
            renderNanos = System.nanoTime() - renderStarted;

            long readbackStarted = System.nanoTime();
            guard.preparePixelReadback();
            boolean resolved = request.samples == 2 && !guard.openGlEs
                && frames.readResolved(framebuffer, request.width, request.height);
            if (!resolved) {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebufferId);
                GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
                frames.readPixels(renderWidth, renderHeight, guard.openGlEs);
            }
            verifyNoGlError(request, "pixel-readback");
            readbackNanos = System.nanoTime() - readbackStarted;

            long conversionStarted = System.nanoTime();
            image = null;
            if (convertImage) {
                image = resolved ? RenderedImage.fromResolved(frames.pixels, request.width, request.height)
                    : RenderedImage.fromSamples(frames.pixels, request.width, request.height, request.samples);
            }
            conversionNanos = System.nanoTime() - conversionStarted;
        } finally {
            try {
                if (framebuffer != null) framebuffer.deleteFramebuffer();
            } finally {
                GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previousRenderbuffer);
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, previousUnpackBuffer);
                guard.close();
            }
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

    /** Reuses readback storage, a shader and a resolve target across an export's still and animation frames. */
    public static final class Frames implements AutoCloseable {

        private final SupersampleResolve resolve = new SupersampleResolve();
        private ByteBuffer storage;
        private IntBuffer pixels;
        private boolean gpuUnavailable;

        public Result render(OffscreenRenderRequest request, RenderCallback callback) throws Exception {
            return renderFrame(request, callback, this, true);
        }

        /** Bottom-up premultiplied ARGB for one silhouette probe. The next read reuses its storage. */
        public IntBuffer renderProbe(OffscreenRenderRequest request, RenderCallback callback) throws Exception {
            if (request.samples != 1) throw new IllegalArgumentException("A silhouette probe requires one sample");
            renderFrame(request, callback, this, false);
            return pixels.asReadOnlyBuffer();
        }

        private boolean readResolved(Framebuffer source, int width, int height) {
            if (gpuUnavailable || !GLContext.getCapabilities().OpenGL30) return false;
            try {
                resolve.draw(source.framebufferTexture, width, height);
                readPixels(width, height, false);
                int error = GL11.glGetError();
                if (error != GL11.GL_NO_ERROR)
                    throw new IllegalStateException("GL error 0x" + Integer.toHexString(error));
                return true;
            } catch (IOException | RuntimeException | LinkageError failure) {
                gpuUnavailable = true;
                resolve.close();
                // The callback was checked before entering the optional pass. Keep its source intact for the CPU retry.
                for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
                    // A lost context can keep reporting errors. Leave the retry to the checked readback below.
                }
                WikiShot.LOG.warn("GPU downsampling unavailable, using CPU samples for this export", failure);
                return false;
            }
        }

        private void readPixels(int width, int height, boolean openGlEs) {
            int count = width * height;
            if (pixels == null || pixels.capacity() < count) {
                storage = BufferUtils.createByteBuffer(count * Integer.BYTES);
                pixels = storage.asIntBuffer();
            }
            pixels.clear();
            pixels.limit(count);
            if (openGlEs) {
                // ES guarantees RGBA bytes. Read RRGGBBAA in address order on either endian host.
                storage.clear();
                storage.limit(count * Integer.BYTES);
                GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, storage);
                IntBuffer rgba = storage.order(ByteOrder.BIG_ENDIAN)
                    .asIntBuffer();
                for (int i = 0; i < count; i++) pixels.put(i, Integer.rotateRight(rgba.get(i), Byte.SIZE));
                return;
            }
            GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
        }

        @Override
        public void close() {
            resolve.close();
            storage = null;
            pixels = null;
        }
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
