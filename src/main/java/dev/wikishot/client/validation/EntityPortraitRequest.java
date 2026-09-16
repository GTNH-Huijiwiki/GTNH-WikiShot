package dev.wikishot.client.validation;

import dev.wikishot.client.render.CameraState;

/** Feature-level parameters. A GUI or command may supply either auto-fit settings or a complete camera. */
public final class EntityPortraitRequest {

    public static final int DEFAULT_WIDTH = 1024;
    public static final int DEFAULT_HEIGHT = 1024;
    public static final float DEFAULT_AZIMUTH = -35.0F;
    public static final float DEFAULT_ELEVATION = 15.0F;
    public static final double DEFAULT_PADDING = 1.10D;

    public final String entityId;
    public final int width;
    public final int height;
    public final float azimuth;
    public final float elevation;
    public final double padding;
    public final CameraState cameraOverride;

    private EntityPortraitRequest(String entityId, int width, int height, float azimuth, float elevation,
        double padding, CameraState cameraOverride) {
        this.entityId = entityId;
        this.width = width;
        this.height = height;
        this.azimuth = azimuth;
        this.elevation = elevation;
        this.padding = padding;
        this.cameraOverride = cameraOverride;
    }

    public static EntityPortraitRequest automatic(String entityId) {
        return automatic(entityId, DEFAULT_AZIMUTH, DEFAULT_ELEVATION, DEFAULT_PADDING);
    }

    public static EntityPortraitRequest automatic(String entityId, float azimuth, float elevation, double padding) {
        if (entityId == null || entityId.trim()
            .isEmpty()) throw new IllegalArgumentException("Entity id is required");
        if (!Float.isFinite(azimuth) || !Float.isFinite(elevation)) {
            throw new IllegalArgumentException("Camera angles must be finite");
        }
        if (elevation <= -89.0F || elevation >= 89.0F) {
            throw new IllegalArgumentException("Camera elevation must be between -89 and 89 degrees");
        }
        if (padding < 1.0D || padding > 4.0D) {
            throw new IllegalArgumentException("Camera padding must be between 1 and 4");
        }
        return new EntityPortraitRequest(entityId, DEFAULT_WIDTH, DEFAULT_HEIGHT, azimuth, elevation, padding, null);
    }

    public static EntityPortraitRequest withCamera(String entityId, int width, int height, CameraState camera) {
        if (entityId == null || entityId.trim()
            .isEmpty()) throw new IllegalArgumentException("Entity id is required");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image size must be positive");
        if (camera == null) throw new IllegalArgumentException("Camera is required");
        return new EntityPortraitRequest(entityId, width, height, 0.0F, 0.0F, 1.0D, camera);
    }
}
