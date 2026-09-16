package dev.wikishot.client.render;

/** Fits all eight corners of a box into an orthographic camera. */
public final class OrthographicCameraFitter {

    private OrthographicCameraFitter() {}

    public static CameraState fit(Bounds3d bounds, int width, int height, float yaw, float pitch, double padding) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image size must be positive");
        if (padding < 1.0D || padding > 4.0D) {
            throw new IllegalArgumentException("Camera padding must be between 1 and 4");
        }

        double halfX = bounds.sizeX() * 0.5D;
        double halfY = bounds.sizeY() * 0.5D;
        double halfZ = bounds.sizeZ() * 0.5D;
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double cosYaw = Math.cos(yawRadians);
        double sinYaw = Math.sin(yawRadians);
        double cosPitch = Math.cos(pitchRadians);
        double sinPitch = Math.sin(pitchRadians);
        double projectedHalfWidth = 0.0D;
        double projectedHalfHeight = 0.0D;
        double projectedHalfDepth = 0.0D;

        for (int xSign = -1; xSign <= 1; xSign += 2) {
            for (int ySign = -1; ySign <= 1; ySign += 2) {
                for (int zSign = -1; zSign <= 1; zSign += 2) {
                    double x = xSign * halfX;
                    double y = ySign * halfY;
                    double z = zSign * halfZ;
                    double rotatedX = cosYaw * x + sinYaw * z;
                    double yawDepth = -sinYaw * x + cosYaw * z;
                    double rotatedY = cosPitch * y - sinPitch * yawDepth;
                    double rotatedDepth = sinPitch * y + cosPitch * yawDepth;
                    projectedHalfWidth = Math.max(projectedHalfWidth, Math.abs(rotatedX));
                    projectedHalfHeight = Math.max(projectedHalfHeight, Math.abs(rotatedY));
                    projectedHalfDepth = Math.max(projectedHalfDepth, Math.abs(rotatedDepth));
                }
            }
        }

        double aspect = (double) width / (double) height;
        double halfHeight = Math.max(projectedHalfHeight, projectedHalfWidth / aspect) * padding;
        halfHeight = Math.max(halfHeight, 0.5D);
        double distance = Math.max(12.0D, projectedHalfDepth * 3.0D + 4.0D);
        double near = 0.1D;
        double far = distance + projectedHalfDepth * 2.0D + 16.0D;
        return CameraState.orthographic(
            bounds.centerX(),
            bounds.centerY(),
            bounds.centerZ(),
            yaw,
            pitch,
            distance,
            halfHeight,
            near,
            far);
    }
}
