package dev.wikishot.client.module;

import java.nio.FloatBuffer;

import net.minecraft.client.renderer.ActiveRenderInfo;

/**
 * Tells TileEntity renderers where the export camera is.
 *
 * <p>
 * A renderer that turns something towards the viewer reads {@code ActiveRenderInfo.object*}, relative to the
 * coordinates it is drawn at. The world renderer leaves the player's view there, which offscreen points at an
 * unrelated spot and follows however the player happens to be looking; GregTech's black hole came out edge-on, and
 * differently from one client start to the next. The export camera is orthographic, so it lies the same way from every
 * block. Closing restores the player's values.
 * </p>
 */
final class OffscreenViewPoint implements AutoCloseable {

    /** Far enough that the direction to the camera is the same anywhere on a block. */
    private static final double DISTANCE = 1024.0D;

    private final float previousX = ActiveRenderInfo.objectX;
    private final float previousY = ActiveRenderInfo.objectY;
    private final float previousZ = ActiveRenderInfo.objectZ;
    private final double towardsX;
    private final double towardsY;
    private final double towardsZ;

    /** @param modelView the column-major model-view matrix the scene is drawn with */
    OffscreenViewPoint(FloatBuffer modelView) {
        // The model-space direction along which eye depth grows towards the viewer.
        double x = modelView.get(2);
        double y = modelView.get(6);
        double z = modelView.get(10);
        double length = Math.sqrt(x * x + y * y + z * z);
        double scale = length == 0.0D ? 0.0D : DISTANCE / length;
        towardsX = x * scale;
        towardsY = y * scale;
        towardsZ = z * scale;
    }

    /** Places the viewer in front of the block centred at these model coordinates. */
    void lookAt(double x, double y, double z) {
        ActiveRenderInfo.objectX = (float) (x + towardsX);
        ActiveRenderInfo.objectY = (float) (y + towardsY);
        ActiveRenderInfo.objectZ = (float) (z + towardsZ);
    }

    @Override
    public void close() {
        ActiveRenderInfo.objectX = previousX;
        ActiveRenderInfo.objectY = previousY;
        ActiveRenderInfo.objectZ = previousZ;
    }
}
