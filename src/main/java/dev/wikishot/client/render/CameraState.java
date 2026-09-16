package dev.wikishot.client.render;

/** Immutable, subject-agnostic camera parameters accepted by the off-screen pipeline. */
public final class CameraState {

    public enum Projection {
        ORTHOGRAPHIC,
        PERSPECTIVE
    }

    public final Projection projection;
    public final double targetX;
    public final double targetY;
    public final double targetZ;
    public final float yaw;
    public final float pitch;
    public final double distance;
    public final double orthographicHalfHeight;
    public final float fieldOfView;
    public final double nearPlane;
    public final double farPlane;
    /** Projection-space composition offset as a fraction of the output dimensions. */
    public final double screenOffsetX;
    public final double screenOffsetY;

    private CameraState(Projection projection, double targetX, double targetY, double targetZ, float yaw, float pitch,
        double distance, double orthographicHalfHeight, float fieldOfView, double nearPlane, double farPlane,
        double screenOffsetX, double screenOffsetY) {
        this.projection = projection;
        this.targetX = targetX;
        this.targetY = targetY;
        this.targetZ = targetZ;
        this.yaw = yaw;
        this.pitch = pitch;
        this.distance = distance;
        this.orthographicHalfHeight = orthographicHalfHeight;
        this.fieldOfView = fieldOfView;
        this.nearPlane = nearPlane;
        this.farPlane = farPlane;
        this.screenOffsetX = screenOffsetX;
        this.screenOffsetY = screenOffsetY;
        validate();
    }

    public static CameraState orthographic(double targetX, double targetY, double targetZ, float yaw, float pitch,
        double distance, double halfHeight, double nearPlane, double farPlane) {
        return new CameraState(
            Projection.ORTHOGRAPHIC,
            targetX,
            targetY,
            targetZ,
            yaw,
            pitch,
            distance,
            halfHeight,
            45.0F,
            nearPlane,
            farPlane,
            0.0D,
            0.0D);
    }

    public static CameraState perspective(double targetX, double targetY, double targetZ, float yaw, float pitch,
        double distance, float fieldOfView, double nearPlane, double farPlane) {
        return new CameraState(
            Projection.PERSPECTIVE,
            targetX,
            targetY,
            targetZ,
            yaw,
            pitch,
            distance,
            1.0D,
            fieldOfView,
            nearPlane,
            farPlane,
            0.0D,
            0.0D);
    }

    /** Applies a final screen-space pan after subject framing and silhouette calibration. */
    public CameraState withScreenOffset(double offsetX, double offsetY) {
        return new CameraState(
            projection,
            targetX,
            targetY,
            targetZ,
            yaw,
            pitch,
            distance,
            orthographicHalfHeight,
            fieldOfView,
            nearPlane,
            farPlane,
            offsetX,
            offsetY);
    }

    private void validate() {
        requireFinite(targetX, "targetX");
        requireFinite(targetY, "targetY");
        requireFinite(targetZ, "targetZ");
        requireFinite(yaw, "yaw");
        requireFinite(pitch, "pitch");
        requireFinite(distance, "distance");
        requireFinite(orthographicHalfHeight, "orthographicHalfHeight");
        requireFinite(fieldOfView, "fieldOfView");
        requireFinite(nearPlane, "nearPlane");
        requireFinite(farPlane, "farPlane");
        requireFinite(screenOffsetX, "screenOffsetX");
        requireFinite(screenOffsetY, "screenOffsetY");
        if (distance <= 0.0D || nearPlane <= 0.0D || farPlane <= nearPlane) {
            throw new IllegalArgumentException("Invalid camera clipping or distance");
        }
        if (projection == Projection.ORTHOGRAPHIC && orthographicHalfHeight <= 0.0D) {
            throw new IllegalArgumentException("Orthographic half-height must be positive");
        }
        if (projection == Projection.PERSPECTIVE && (fieldOfView <= 1.0F || fieldOfView >= 179.0F)) {
            throw new IllegalArgumentException("Perspective field of view must be between 1 and 179 degrees");
        }
    }

    private static void requireFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
