package dev.wikishot.client.validation;

import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;

import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OrthographicCameraFitter;

/** Entity-aware policy that turns a live entity and portrait intent into generic camera data. */
final class EntityPortraitCameraFactory {

    // Minecraft's model front is opposite the old validation camera; azimuth is relative to this direction.
    private static final float MODEL_FRONT_YAW = 180.0F;

    CameraPlan create(Entity entity, EntityPortraitRequest request) {
        Bounds3d bounds = boundsOf(entity);
        if (request.cameraOverride != null) {
            return new CameraPlan(bounds, request.cameraOverride, "explicit");
        }
        float absoluteYaw = normalizeDegrees(MODEL_FRONT_YAW + request.azimuth);
        CameraState camera = OrthographicCameraFitter
            .fit(bounds, request.width, request.height, absoluteYaw, request.elevation, request.padding);
        return new CameraPlan(bounds, camera, "entity-aabb-eight-corners");
    }

    private static Bounds3d boundsOf(Entity entity) {
        AxisAlignedBB box = entity.boundingBox;
        if (box != null && box.maxX > box.minX && box.maxY > box.minY && box.maxZ > box.minZ) {
            return new Bounds3d(
                box.minX - entity.posX,
                box.minY - entity.posY,
                box.minZ - entity.posZ,
                box.maxX - entity.posX,
                box.maxY - entity.posY,
                box.maxZ - entity.posZ);
        }
        double halfWidth = Math.max(0.25D, entity.width * 0.5D);
        return new Bounds3d(-halfWidth, 0.0D, -halfWidth, halfWidth, Math.max(0.5D, entity.height), halfWidth);
    }

    private static float normalizeDegrees(float angle) {
        float normalized = angle % 360.0F;
        return normalized < 0.0F ? normalized + 360.0F : normalized;
    }

    static final class CameraPlan {

        final Bounds3d bounds;
        final CameraState camera;
        final String source;

        private CameraPlan(Bounds3d bounds, CameraState camera, String source) {
            this.bounds = bounds;
            this.camera = camera;
            this.source = source;
        }
    }
}
