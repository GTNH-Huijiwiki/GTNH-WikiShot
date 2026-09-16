package dev.wikishot.client.validation;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Locale;

import javax.imageio.ImageIO;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;

import dev.wikishot.WikiShot;
import dev.wikishot.client.module.EntityPortraitSession;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OffscreenRenderRequest;
import dev.wikishot.client.render.OffscreenRenderer;
import dev.wikishot.client.render.RenderedImage;

/** Monster-portrait adapter. Entity policy stays here; the FBO pipeline remains subject-neutral. */
final class EntityPortraitRenderer {

    static final int WIDTH = EntityPortraitRequest.DEFAULT_WIDTH;
    static final int HEIGHT = EntityPortraitRequest.DEFAULT_HEIGHT;
    private static final float PARTIAL_TICKS = 0.0F;
    private final Minecraft minecraft;

    EntityPortraitRenderer(Minecraft minecraft) {
        this.minecraft = minecraft;
    }

    Result render(File outputDirectory, String runId, EntityRegistrySnapshot.Entry registration,
        EntityPortraitRequest request) throws Exception {
        long totalStarted = System.nanoTime();
        long prepareStarted = System.nanoTime();
        try (EntityPortraitSession session = EntityPortraitSession
            .open(minecraft, registration.id, registration.entityClass)) {
            Entity entity = session.entity();
            EntityPortraitCameraFactory.CameraPlan plan = new EntityPortraitCameraFactory().create(entity, request);
            long prepareNanos = System.nanoTime() - prepareStarted;
            logPlan(runId, registration, entity, session.rendererName(), request, plan);

            OffscreenRenderer.Result rendered = new OffscreenRenderer().render(
                new OffscreenRenderRequest(request.width, request.height, plan.camera, "entity", runId),
                session::render);
            validateImage(rendered.image, request.width, request.height);
            WikiShot.LOG.info(
                "[entity:{}] GPU complete: fbo={}, texture={}, visiblePixels={}, transparentPixels={}, "
                    + "distinctVisibleRgb={}, bounds=[{},{}]-[{},{}], occupancy={}x{}",
                runId,
                rendered.framebufferId,
                rendered.framebufferTexture,
                rendered.image.visiblePixels,
                rendered.image.transparentPixels,
                rendered.image.distinctVisibleRgbColors,
                rendered.image.minX,
                rendered.image.minY,
                rendered.image.maxX,
                rendered.image.maxY,
                rendered.image.maxX - rendered.image.minX + 1,
                rendered.image.maxY - rendered.image.minY + 1);

            File output = new File(outputDirectory, fileName(registration.id));
            long pngStarted = System.nanoTime();
            writeAndVerifyPng(rendered.image, output, request.width, request.height);
            long pngNanos = System.nanoTime() - pngStarted;
            long totalNanos = System.nanoTime() - totalStarted;
            WikiShot.LOG.info(
                "[entity:{}] PASS output={} bytes={} timingsMs={{prepare={}, render={}, readback={}, convert={}, "
                    + "png={}, pipeline={}, total={}}}",
                runId,
                output.getAbsolutePath(),
                output.length(),
                millis(prepareNanos),
                millis(rendered.renderNanos),
                millis(rendered.readbackNanos),
                millis(rendered.conversionNanos),
                millis(pngNanos),
                millis(rendered.totalNanos),
                millis(totalNanos));
            return new Result(output, session.rendererClass(), totalNanos);
        }
    }

    private void logPlan(String runId, EntityRegistrySnapshot.Entry registration, Entity entity, String rendererName,
        EntityPortraitRequest request, EntityPortraitCameraFactory.CameraPlan plan) {
        CameraState camera = plan.camera;
        WikiShot.LOG.info(
            "[entity:{}] Renderer resolved: entityId={}, entityClass={}, rendererClass={}, nativeWorld={}, "
                + "entitySize={}x{}, partialTicks={}",
            runId,
            registration.id,
            entity.getClass()
                .getName(),
            rendererName,
            entity.worldObj == minecraft.theWorld,
            entity.width,
            entity.height,
            PARTIAL_TICKS);
        WikiShot.LOG.info(
            "[entity:{}] Camera plan: source={}, image={}x{}, box=[{},{},{}]-[{},{},{}], projection={}, "
                + "target=({},{},{}), yaw={}, pitch={}, distance={}, orthoHalfHeight={}, near={}, far={}, "
                + "autoInput={{azimuth={}, elevation={}, padding={}}}",
            runId,
            plan.source,
            request.width,
            request.height,
            decimal(plan.bounds.minX),
            decimal(plan.bounds.minY),
            decimal(plan.bounds.minZ),
            decimal(plan.bounds.maxX),
            decimal(plan.bounds.maxY),
            decimal(plan.bounds.maxZ),
            camera.projection,
            decimal(camera.targetX),
            decimal(camera.targetY),
            decimal(camera.targetZ),
            decimal(camera.yaw),
            decimal(camera.pitch),
            decimal(camera.distance),
            decimal(camera.orthographicHalfHeight),
            decimal(camera.nearPlane),
            decimal(camera.farPlane),
            decimal(request.azimuth),
            decimal(request.elevation),
            decimal(request.padding));
    }

    private static void validateImage(RenderedImage image, int width, int height) throws IOException {
        if (image.visiblePixels <= 0 || image.transparentPixels <= 0) {
            throw new IOException(
                "Entity portrait failed alpha validation: visible=" + image.visiblePixels
                    + ", transparent="
                    + image.transparentPixels);
        }
        if (image.distinctVisibleRgbColors < 16) {
            throw new IOException(
                "Entity portrait failed texture-diversity validation: distinctVisibleRgb="
                    + image.distinctVisibleRgbColors);
        }
        if (image.minX <= 1 || image.minY <= 1 || image.maxX >= width - 2 || image.maxY >= height - 2) {
            throw new IOException(
                "Entity portrait touches the image edge; camera fit is clipped: bounds=[" + image.minX
                    + ','
                    + image.minY
                    + "]-["
                    + image.maxX
                    + ','
                    + image.maxY
                    + ']');
        }
    }

    private static void writeAndVerifyPng(RenderedImage image, File output, int width, int height) throws IOException {
        if (!ImageIO.write(image.image, "png", output)) throw new IOException("No PNG writer is available");
        if (!output.isFile() || output.length() == 0L) {
            throw new IOException("PNG writer produced an empty or missing file: " + output.getAbsolutePath());
        }
        BufferedImage verification = ImageIO.read(output);
        if (verification == null || verification.getWidth() != width || verification.getHeight() != height) {
            throw new IOException("PNG verification failed for " + output.getAbsolutePath());
        }
    }

    private static String fileName(String entityId) {
        String safe = entityId.trim()
            .replaceAll("[^A-Za-z0-9._-]+", "-");
        return (safe.isEmpty() ? "entity" : safe) + ".png";
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0D);
    }

    static final class Result {

        final File output;
        final Class<?> rendererClass;
        final long totalNanos;

        private Result(File output, Class<?> rendererClass, long totalNanos) {
            this.output = output;
            this.rendererClass = rendererClass;
            this.totalNanos = totalNanos;
        }
    }
}
