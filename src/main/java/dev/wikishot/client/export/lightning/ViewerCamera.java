package dev.wikishot.client.export.lightning;

import com.google.gson.JsonObject;

import dev.wikishot.client.gui.contract.StructureCapture;
import dev.wikishot.client.render.CameraState;

/**
 * The Wiki structure viewer's camera that frames a scene exactly as one of WikiShot's pictures does.
 *
 * <p>
 * Both cameras are orthographic and look from the same side, so the conversion is exact. The viewer puts the centre
 * of the scanned box at its origin, where a session's render space puts the box's minimum corner. At zoom 1 it shows
 * 10 blocks from top to bottom, and its yaw turns the other way from the render camera's. It reads the result from
 * the scene's {@code meta.embed_initial_view}, so the first frame a reader sees after loading the scene lines up
 * with the cover picture shown before it.
 * </p>
 */
public final class ViewerCamera {

    /** Half the viewer's visible height in blocks at zoom 1. */
    private static final double VIEWER_HALF_HEIGHT = 5.0D;
    /** The viewer clips everything farther than this from its camera. */
    private static final double VIEWER_FAR_PLANE = 500.0D;

    private ViewerCamera() {}

    /**
     * @param camera a render camera for {@code capture}, in the session's render space
     * @param width  the size of the picture the camera was fitted to; only the aspect ratio matters
     * @param height see {@code width}
     */
    public static JsonObject initialView(CameraState camera, int width, int height, StructureCapture capture) {
        if (camera.projection != CameraState.Projection.ORTHOGRAPHIC) {
            throw new IllegalArgumentException("The structure viewer is orthographic");
        }
        double yaw = Math.toRadians(camera.yaw);
        double pitch = Math.toRadians(camera.pitch);
        double[] right = { Math.cos(yaw), 0.0D, Math.sin(yaw) };
        double[] up = { Math.sin(pitch) * Math.sin(yaw), Math.cos(pitch), -Math.sin(pitch) * Math.cos(yaw) };
        double[] towardsCamera = { -Math.cos(pitch) * Math.sin(yaw), Math.sin(pitch), Math.cos(pitch) * Math.cos(yaw) };
        double halfHeight = camera.orthographicHalfHeight;
        double halfWidth = halfHeight * width / height;
        double shiftRight = -2.0D * camera.screenOffsetX * halfWidth;
        double shiftUp = 2.0D * camera.screenOffsetY * halfHeight;
        double[] half = { (capture.maximumX - capture.minimumX + 1) * 0.5D,
            (capture.maximumY - capture.minimumY + 1) * 0.5D, (capture.maximumZ - capture.minimumZ + 1) * 0.5D };
        double[] target = { camera.targetX, camera.targetY, camera.targetZ };
        double[] centre = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            centre[axis] = target[axis] + right[axis] * shiftRight + up[axis] * shiftUp - half[axis];
        }
        // The picture does not change along the line of sight, so the viewer's orbit pivot is moved along it to
        // where it passes closest to the middle of the structure.
        double depth = centre[0] * towardsCamera[0] + centre[1] * towardsCamera[1] + centre[2] * towardsCamera[2];
        for (int axis = 0; axis < 3; axis++) centre[axis] -= depth * towardsCamera[axis];

        double radius = Math.sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2]);
        double distance = Math.max(10.0D, Math.min(radius * 2.0D + 5.0D, VIEWER_FAR_PLANE - radius - 10.0D));

        JsonObject pivot = new JsonObject();
        pivot.addProperty("x", round(centre[0]));
        pivot.addProperty("y", round(centre[1]));
        pivot.addProperty("z", round(centre[2]));
        JsonObject view = new JsonObject();
        view.add("target", pivot);
        view.addProperty("yawDeg", round(wrapDegrees(-camera.yaw)));
        view.addProperty("elevationDeg", round(camera.pitch));
        view.addProperty("distance", round(distance));
        view.addProperty("zoom", Math.round(VIEWER_HALF_HEIGHT / halfHeight * 1.0E6D) / 1.0E6D);
        return view;
    }

    private static double wrapDegrees(double value) {
        double wrapped = value % 360.0D;
        if (wrapped > 180.0D) wrapped -= 360.0D;
        if (wrapped <= -180.0D) wrapped += 360.0D;
        return wrapped;
    }

    private static double round(double value) {
        double rounded = Math.round(value * 10000.0D) / 10000.0D;
        return rounded == 0.0D ? 0.0D : rounded;
    }
}
