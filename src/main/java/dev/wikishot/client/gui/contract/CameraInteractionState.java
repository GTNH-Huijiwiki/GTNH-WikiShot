package dev.wikishot.client.gui.contract;

import dev.wikishot.client.render.CameraState;

/** Relative UI camera values which a module resolves against the selected subject's bounds. */
public final class CameraInteractionState {

    public static final float ELEVATION_LIMIT = 89.0F;
    public static final double MIN_SCALE = 0.05D;
    public static final double MAX_SCALE = 20.0D;

    public final CameraState.Projection projection;
    public final float azimuth;
    public final float elevation;
    public final float roll;
    /** 1 = auto-fit; below 1 is tighter/zoomed in; above 1 leaves more room. */
    public final double orthographicScale;
    /** 1 = module default; below 1 is closer; above 1 is farther away. */
    public final double perspectiveDistanceScale;
    public final float fieldOfView;
    /** Target offsets are normalized against the selected subject bounds, not absolute world units. */
    public final double targetOffsetX;
    public final double targetOffsetY;
    public final double targetOffsetZ;
    /** Final composition offset as a fraction of the output width; positive moves the subject right. */
    public final double screenOffsetX;
    /** Final composition offset as a fraction of the output height; positive moves the subject down. */
    public final double screenOffsetY;

    public CameraInteractionState(CameraState.Projection projection, float azimuth, float elevation, float roll,
        double orthographicScale, double perspectiveDistanceScale, float fieldOfView, double targetOffsetX,
        double targetOffsetY, double targetOffsetZ) {
        this(
            projection,
            azimuth,
            elevation,
            roll,
            orthographicScale,
            perspectiveDistanceScale,
            fieldOfView,
            targetOffsetX,
            targetOffsetY,
            targetOffsetZ,
            0.0D,
            0.0D);
    }

    public CameraInteractionState(CameraState.Projection projection, float azimuth, float elevation, float roll,
        double orthographicScale, double perspectiveDistanceScale, float fieldOfView, double targetOffsetX,
        double targetOffsetY, double targetOffsetZ, double screenOffsetX, double screenOffsetY) {
        if (projection == null) throw new IllegalArgumentException("Projection is required");
        Contracts.requireFinite(azimuth, "azimuth");
        Contracts.requireFinite(elevation, "elevation");
        Contracts.requireFinite(roll, "roll");
        Contracts.requireFinite(orthographicScale, "orthographic scale");
        Contracts.requireFinite(perspectiveDistanceScale, "perspective distance scale");
        Contracts.requireFinite(fieldOfView, "field of view");
        Contracts.requireFinite(targetOffsetX, "target offset X");
        Contracts.requireFinite(targetOffsetY, "target offset Y");
        Contracts.requireFinite(targetOffsetZ, "target offset Z");
        Contracts.requireFinite(screenOffsetX, "screen offset X");
        Contracts.requireFinite(screenOffsetY, "screen offset Y");
        if (Math.abs(elevation) >= ELEVATION_LIMIT) {
            throw new IllegalArgumentException("Elevation must be between -89 and 89 degrees");
        }
        if (orthographicScale < MIN_SCALE || orthographicScale > MAX_SCALE) {
            throw new IllegalArgumentException("Orthographic scale must be between 0.05 and 20");
        }
        if (perspectiveDistanceScale < MIN_SCALE || perspectiveDistanceScale > MAX_SCALE) {
            throw new IllegalArgumentException("Perspective distance scale must be between 0.05 and 20");
        }
        if (fieldOfView <= 1.0F || fieldOfView >= 179.0F) {
            throw new IllegalArgumentException("Field of view must be between 1 and 179 degrees");
        }
        this.projection = projection;
        this.azimuth = azimuth;
        this.elevation = elevation;
        this.roll = roll;
        this.orthographicScale = orthographicScale;
        this.perspectiveDistanceScale = perspectiveDistanceScale;
        this.fieldOfView = fieldOfView;
        this.targetOffsetX = targetOffsetX;
        this.targetOffsetY = targetOffsetY;
        this.targetOffsetZ = targetOffsetZ;
        this.screenOffsetX = screenOffsetX;
        this.screenOffsetY = screenOffsetY;
    }

    public static CameraInteractionState orthographic(float azimuth, float elevation) {
        return new CameraInteractionState(
            CameraState.Projection.ORTHOGRAPHIC,
            azimuth,
            elevation,
            0.0F,
            1.0D,
            1.0D,
            45.0F,
            0.0D,
            0.0D,
            0.0D);
    }
}
