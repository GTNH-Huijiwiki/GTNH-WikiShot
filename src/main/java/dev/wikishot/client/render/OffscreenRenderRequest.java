package dev.wikishot.client.render;

public final class OffscreenRenderRequest {

    public final int width;
    public final int height;
    public final CameraState camera;
    public final String logChannel;
    public final String runId;
    public final float clearRed;
    public final float clearGreen;
    public final float clearBlue;
    public final float clearAlpha;
    /** How many samples the renderer takes along each side of a pixel and averages: 1 leaves edges hard. */
    public final int samples;

    public OffscreenRenderRequest(int width, int height, CameraState camera, String logChannel, String runId) {
        this(width, height, camera, logChannel, runId, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    public OffscreenRenderRequest(int width, int height, CameraState camera, String logChannel, String runId,
        float clearRed, float clearGreen, float clearBlue, float clearAlpha) {
        this(width, height, camera, logChannel, runId, clearRed, clearGreen, clearBlue, clearAlpha, 1);
    }

    private OffscreenRenderRequest(int width, int height, CameraState camera, String logChannel, String runId,
        float clearRed, float clearGreen, float clearBlue, float clearAlpha, int samples) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image size must be positive");
        if (camera == null) throw new IllegalArgumentException("Camera is required");
        this.width = width;
        this.height = height;
        this.camera = camera;
        this.logChannel = logChannel;
        this.runId = runId;
        this.clearRed = channel(clearRed, "clear red");
        this.clearGreen = channel(clearGreen, "clear green");
        this.clearBlue = channel(clearBlue, "clear blue");
        this.clearAlpha = channel(clearAlpha, "clear alpha");
        this.samples = samples;
    }

    /** The same picture, anti-aliased by rendering it {@code factor} times as large along each side. */
    public OffscreenRenderRequest supersampled(int factor) {
        if (factor < 1) throw new IllegalArgumentException("Sample factor must be positive: " + factor);
        return new OffscreenRenderRequest(
            width,
            height,
            camera,
            logChannel,
            runId,
            clearRed,
            clearGreen,
            clearBlue,
            clearAlpha,
            factor);
    }

    private static float channel(float value, String name) {
        if (Float.isNaN(value) || value < 0.0F || value > 1.0F) {
            throw new IllegalArgumentException(name + " must be between 0 and 1");
        }
        return value;
    }
}
