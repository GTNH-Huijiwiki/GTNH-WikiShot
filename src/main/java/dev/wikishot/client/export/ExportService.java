package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import dev.wikishot.WikiShot;
import dev.wikishot.client.export.lightning.LightningSceneExporter;
import dev.wikishot.client.export.lightning.ViewerCamera;
import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.StructureCapture;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OffscreenRenderRequest;
import dev.wikishot.client.render.OffscreenRenderer;
import dev.wikishot.client.render.RenderClock;
import dev.wikishot.client.render.RenderEnvironmentGate;
import dev.wikishot.client.render.RenderedImage;

/** Shared single-image export path used by immediate GUI and queued exports. */
public final class ExportService {

    /** Starts the file name of everything exported from a block structure, so a wiki can tell them apart. */
    private static final String STRUCTURE_PREFIX = "structure_";

    /** Added to a picture's name for the animation of the same picture. */
    private static final String ANIMATION_NAME = "_dynamic";
    private static final int SUPERSAMPLES = 2;
    private static final int LARGEST_SUPERSAMPLED = 2048;

    private final Minecraft minecraft;
    private final SilhouetteCameraCalibrator batchCalibrator = new SilhouetteCameraCalibrator();
    private final RenderCache cache;
    private boolean animations = true;
    private boolean reuse = true;
    /** The files and the base name of the export in progress, for the cache. */
    private final List<File> written = new ArrayList<>();
    private String stemOfLastExport = "";

    public ExportService(Minecraft minecraft) {
        if (minecraft == null) throw new IllegalArgumentException("Minecraft is required");
        this.minecraft = minecraft;
        this.cache = new RenderCache(minecraft.mcDataDir);
    }

    /**
     * What the following exports do: whether a running machine that moves also gets an animation, and whether an export
     * that was made before is copied instead of made again. An unattended job sets both.
     */
    public void configure(boolean writeAnimations, boolean reuseExports) {
        animations = writeAnimations;
        reuse = reuseExports;
    }

    /** A queued export: made again only when something that goes into it changed. */
    public ExportResult export(RenderModule module, ExportRequest request, String channel, String correlationId) {
        if (!reuse || module == null || request == null || !module.reusableExports()) {
            return export(module, request, null, batchCalibrator, channel, correlationId);
        }
        long started = System.nanoTime();
        String key;
        try {
            key = cache.key(request, animations);
            File restored = cache.restore(key, request, new Date());
            if (restored != null) {
                WikiShot.LOG.info(
                    "Export PASS (cached): channel={}, correlation={}, module={}, subject={}, output={}",
                    channel,
                    correlationId,
                    request.moduleId,
                    request.subjectId,
                    restored.getAbsolutePath());
                return ExportResult.success(restored, System.nanoTime() - started);
            }
        } catch (IOException | RuntimeException failure) {
            WikiShot.LOG.warn("Export cache unavailable: subject={}", request.subjectId, failure);
            return export(module, request, null, batchCalibrator, channel, correlationId);
        }
        written.clear();
        ExportResult result = export(module, request, null, batchCalibrator, channel, correlationId);
        if (result.success) {
            List<File> companions = new ArrayList<>(written);
            companions.remove(result.output);
            cache.store(key, request, stemOfLastExport, result.output, companions);
        }
        return result;
    }

    public ExportResult export(RenderModule module, ExportRequest request, RenderSubjectSession borrowedSession,
        SilhouetteCameraCalibrator calibrationCache, String channel, String correlationId) {
        written.clear();
        stemOfLastExport = "";
        long started = System.nanoTime();
        RenderSubjectSession session = borrowedSession;
        boolean ownsSession = session == null;
        Date exportDate = new Date();
        String runId = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(exportDate) + "-"
            + safeCorrelation(correlationId);
        // Held from before the scene is built, so the same export draws the same pixels whenever it runs.
        try (RenderClock clock = RenderClock.hold(); OffscreenRenderer.Frames frames = new OffscreenRenderer.Frames()) {
            validate(module, request, session, calibrationCache);
            RenderEnvironmentGate.validate(minecraft, runId, channel, request.output.width, request.output.height);
            if (session == null) session = module.openSession(request.subjectId, request.subjectParameters);
            if (request.format == ExportFormat.LIGHTNING_SCENE) {
                return exportScene(
                    module,
                    request,
                    session,
                    calibrationCache,
                    exportDate,
                    started,
                    runId,
                    channel,
                    correlationId);
            }
            CameraState camera = frame(
                request,
                session,
                calibrationCache,
                request.output.width,
                request.output.height,
                started);
            BackgroundSettings background = request.output.background;
            OffscreenRenderRequest picture = new OffscreenRenderRequest(
                request.output.width,
                request.output.height,
                camera,
                channel,
                runId,
                background.clearRed(),
                background.clearGreen(),
                background.clearBlue(),
                background.clearAlpha()).supersampled(samples(module, request.output.width, request.output.height));
            boolean animate = animations && request.format == ExportFormat.WEBP
                && module.showsRunning(request.subjectId, request.subjectParameters);
            List<TextureAtlasSprite> sprites = animate ? RenderClock.allAnimatedSprites()
                : Collections.<TextureAtlasSprite>emptyList();
            RenderClock.clearSpriteMarks(sprites);
            OffscreenRenderer.Result rendered = frames.render(picture, session::render);
            List<TextureAtlasSprite> drawn = RenderClock.markedSprites(sprites);
            // Checked before a path is allocated: a frame that drew nothing must leave no file behind and must
            // not consume a name in a dump directory, or the next run's report would point at a useless PNG.
            rejectEmptyRender(rendered.image, request);
            File output = ExportPathResolver.allocate(
                minecraft.mcDataDir,
                request.moduleId,
                baseName(module, request),
                request.format.extension,
                exportDate);
            if (module.supportsStructureExport() && request.format == ExportFormat.WEBP) {
                ImageFileWriter.writeStructureWebp(rendered.image.image, output, request.output.fastStructureWebp);
            } else {
                ImageFileWriter.writeAndVerify(rendered.image.image, request.format, output);
            }
            stemOfLastExport = baseName(module, request);
            written.add(output);
            if (animate) {
                writeAnimation(clock, frames, picture, session, rendered.image.image, drawn, output, request.subjectId);
            }
            long elapsed = System.nanoTime() - started;
            WikiShot.LOG.info(
                "Export PASS: channel={}, correlation={}, module={}, subject={}, output={}, size={}x{}, "
                    + "transparent={}, camera={{azimuth={}, elevation={}, scale={}, screenOffset=({},{})}}, bytes={}, "
                    + "timingsMs={{render={}, readback={}, total={}}}",
                channel,
                correlationId,
                request.moduleId,
                request.subjectId,
                output.getAbsolutePath(),
                request.output.width,
                request.output.height,
                background.transparent,
                decimal(request.camera.azimuth),
                decimal(request.camera.elevation),
                decimal(request.camera.orthographicScale),
                decimal(request.camera.screenOffsetX),
                decimal(request.camera.screenOffsetY),
                output.length(),
                millis(rendered.renderNanos),
                millis(rendered.readbackNanos),
                millis(elapsed));
            return ExportResult.success(output, elapsed);
        } catch (VirtualMachineError fatal) {
            WikiShot.LOG.fatal(
                "Export JVM-level failure: channel={}, correlation={}, module={}, subject={}",
                channel,
                correlationId,
                request == null ? "?" : request.moduleId,
                request == null ? "?" : request.subjectId,
                fatal);
            throw fatal;
        } catch (Throwable failure) {
            long elapsed = System.nanoTime() - started;
            String summary = summarize(failure);
            // The camera belongs on the failure line more than on the success one. The most ordinary way for an
            // export to fail is that it framed nothing, and the term that does that -- the screen offset -- leaves
            // yaw, pitch and zoom untouched, so a failure without it cannot be told apart from a scene that
            // rendered nothing at all.
            WikiShot.LOG.error(
                "Export failed: channel={}, correlation={}, module={}, subject={}, elapsedMs={}, "
                    + "camera={{azimuth={}, elevation={}, scale={}, screenOffset=({},{})}}",
                channel,
                correlationId,
                request == null ? "?" : request.moduleId,
                request == null ? "?" : request.subjectId,
                millis(elapsed),
                request == null ? "?" : decimal(request.camera.azimuth),
                request == null ? "?" : decimal(request.camera.elevation),
                request == null ? "?" : decimal(request.camera.orthographicScale),
                request == null ? "?" : decimal(request.camera.screenOffsetX),
                request == null ? "?" : decimal(request.camera.screenOffsetY),
                failure);
            return ExportResult.failure(summary, elapsed);
        } finally {
            if (ownsSession && session != null) {
                try {
                    session.close();
                } catch (RuntimeException failure) {
                    WikiShot.LOG.warn("Failed to close export subject session: {}", session.subjectId(), failure);
                }
            }
            if (ownsSession && calibrationCache == batchCalibrator) calibrationCache.clear();
        }
    }

    /**
     * Pictures of block structures are anti-aliased: their many small, slanted edges look broken otherwise, and a
     * lossy file of the smoothed picture is also the smaller one. Sizes too large to render doubled keep hard edges,
     * as do other subjects.
     */
    private static int samples(RenderModule module, int width, int height) {
        return module.supportsStructureExport() && Math.max(width, height) <= LARGEST_SUPERSAMPLED ? SUPERSAMPLES : 1;
    }

    /** The camera a picture of the given size is taken with. */
    private static CameraState frame(ExportRequest request, RenderSubjectSession session,
        SilhouetteCameraCalibrator calibrationCache, int width, int height, long revision) {
        SilhouetteCameraCalibrator.Calibration calibration = calibrationCache
            .resolve(request.moduleId, request.subjectId, session, request.camera, width, height, revision, true);
        return calibration.apply(session.resolveCamera(request.camera, width, height))
            .withScreenOffset(request.camera.screenOffsetX, request.camera.screenOffsetY);
    }

    /**
     * The structure half of an export: the session's blocks go to Lightning. The picture the Wiki shows before a
     * reader loads the scene is the picture export of the same build, so it is written here under the scene's own name,
     * and the scene opens with the camera that picture was taken with.
     */
    private ExportResult exportScene(RenderModule module, ExportRequest request, RenderSubjectSession session,
        SilhouetteCameraCalibrator calibrationCache, Date exportDate, long started, String runId, String channel,
        String correlationId) throws Exception {
        StructureCapture capture = session.structureCapture();
        if (capture == null) {
            throw new IllegalStateException("This subject is not a block structure: " + request.subjectId);
        }
        String stem = baseName(module, request);
        LightningSceneExporter.Report report = LightningSceneExporter
            .capture(capture, stem, subjectLabel(module, request.subjectId));
        int width = request.output.width;
        int height = request.output.height;
        CameraState camera = frame(request, session, calibrationCache, width, height, started);
        RenderEnvironmentGate.validate(minecraft, runId, channel, width, height);
        // Transparent whatever the picture background is set to: the page's own colour shows through, as it does
        // behind the viewer.
        OffscreenRenderer.Result cover = new OffscreenRenderer().render(
            new OffscreenRenderRequest(width, height, camera, channel, runId + "-cover")
                .supersampled(samples(module, width, height)),
            session::render);
        if (cover.image.visiblePixels <= 0) throw new EmptyRenderException("the scene cover came out empty");
        File output = ExportPathResolver
            .allocate(minecraft.mcDataDir, request.moduleId, stem, request.format.extension, exportDate);
        LightningSceneExporter.write(report, ViewerCamera.initialView(camera, width, height, capture), output);
        stemOfLastExport = stem;
        written.add(output);
        written.add(writeCover(cover.image, output, request.output.fastStructureWebp));
        long elapsed = System.nanoTime() - started;
        WikiShot.LOG.info(
            "Export PASS: channel={}, correlation={}, module={}, subject={}, format=lightning, output={}, {}, "
                + "bytes={}, timingsMs={{total={}}}",
            channel,
            correlationId,
            request.moduleId,
            request.subjectId,
            output.getAbsolutePath(),
            report.summary(),
            output.length(),
            millis(elapsed));
        return ExportResult.structureSuccess(output, report.summary(), elapsed);
    }

    /**
     * The wiki looks up the cover by the scene's exact base name. Intentionally overwrite an earlier same-name
     * picture, including one encoded with another WebP preset, so the viewer shows the cover from this scene export.
     * Java 8 uses the viewer's PNG fallback name.
     */
    private static File writeCover(RenderedImage cover, File scene, boolean fast) throws IOException {
        String name = scene.getName();
        int extension = name.lastIndexOf('.');
        String base = extension < 0 ? name : name.substring(0, extension);
        File webp = new File(scene.getParentFile(), base + "." + ExportFormat.WEBP.extension);
        try {
            ImageFileWriter.writeStructureWebp(cover.image, webp, fast);
            return webp;
        } catch (IOException unavailable) {
            WikiShot.LOG.warn("Scene cover written as PNG, WebP failed: {}", unavailable.getMessage());
            File png = new File(scene.getParentFile(), "Structures-" + base + ".cover.png");
            ImageFileWriter.writeAndVerify(cover.image, ExportFormat.PNG, png);
            return png;
        }
    }

    /** Writes one loop next to a picture of a running machine, if anything in it moves. */
    private void writeAnimation(RenderClock clock, OffscreenRenderer.Frames frames, OffscreenRenderRequest picture,
        RenderSubjectSession session, BufferedImage still, List<TextureAtlasSprite> drawn, File output,
        String subjectId) {
        long started = System.nanoTime();
        try {
            AnimationRecorder.Recording recording = AnimationRecorder
                .record(clock, still, drawn, () -> frames.render(picture, session::render).image.image);
            if (recording == null) return;
            AnimationBudget.Fitted animation = AnimationBudget.fit(recording.frames, recording.frameMillis);
            if (animation == null) return;
            String name = output.getName();
            File file = new File(
                output.getParentFile(),
                name.substring(0, name.lastIndexOf('.')) + ANIMATION_NAME + ".webp");
            Files.write(file.toPath(), animation.file);
            written.add(file);
            WikiShot.LOG.info(
                "Animation written: subject={}, output={}, bytes={}, {}, {}, elapsedMs={}",
                subjectId,
                file.getName(),
                animation.file.length,
                recording.summary,
                animation.summary,
                millis(System.nanoTime() - started));
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            // The static picture is already written and verified; an animation failure degrades to still-only.
            WikiShot.LOG.warn("Animation skipped for {}; keeping still picture", subjectId, failure);
        }
    }

    private static String baseName(RenderModule module, ExportRequest request) {
        String prefix = module.supportsStructureExport() ? STRUCTURE_PREFIX : "";
        return prefix + module.exportFileStem(request.subjectId, request.subjectParameters) + request.fileSuffix;
    }

    private static String subjectLabel(RenderModule module, String subjectId) {
        for (RenderSubjectDescriptor subject : module.snapshotSubjects().entries) {
            if (subject.id.equals(subjectId)) return subject.displayName();
        }
        return subjectId;
    }

    public void clearCalibrationCache() {
        batchCalibrator.clear();
    }

    private static void validate(RenderModule module, ExportRequest request, RenderSubjectSession session,
        SilhouetteCameraCalibrator calibrationCache) {
        if (module == null || request == null || calibrationCache == null) {
            throw new IllegalArgumentException("Export module, request and calibration cache are required");
        }
        if (!module.descriptor().id.equals(request.moduleId)) {
            throw new IllegalArgumentException("Export request module does not match the selected module");
        }
        if (session != null && !session.subjectId()
            .equals(request.subjectId)) {
            throw new IllegalArgumentException("Borrowed session does not match the export subject");
        }
    }

    /**
     * Refuses a frame in which nothing is visible.
     *
     * <p>
     * With a transparent background the framebuffer's alpha channel is the only record of whether any geometry
     * was submitted, so {@code visiblePixels == 0} means the PNG would be entirely transparent: a file that
     * satisfies every other check, is written under an ordinary name, and is worthless. The pipeline already
     * recognises the condition -- {@code SilhouetteCameraCalibrator} logs {@code reason=no-visible-pixels} and
     * falls back to the bounds camera -- but nothing acted on it, so the file was still written and the run was
     * still reported as {@code Export PASS}. That made a frame with nothing in it indistinguishable from a
     * successful export in the log, in the batch report and in the dump index, which is the only channel a user
     * has for reporting a bad picture. Rejecting here is what keeps those three honest.
     * </p>
     *
     * <p>
     * An opaque background cannot be checked this way: it fills every pixel, so {@code visiblePixels} is the
     * whole image however little was drawn. That half is left to the operator's eye, and this method deliberately
     * does not guess at it -- a false rejection would break a working export, which is worse than a blank one.
     * </p>
     */
    private static void rejectEmptyRender(RenderedImage rendered, ExportRequest request) throws IOException {
        if (rendered.visiblePixels > 0) return;
        throw new EmptyRenderException(
            "no visible pixel was rendered (visible=0, transparent=" + rendered.transparentPixels
                + ", size="
                + request.output.width
                + 'x'
                + request.output.height
                + ", transparentBackground="
                + request.output.background.transparent
                + "); the scene produced no geometry, or the camera framed none of it");
    }

    private static String safeCorrelation(String value) {
        if (value == null) return "export";
        String safe = value.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9._-]+", "-");
        return safe.isEmpty() ? "export" : safe;
    }

    private static String summarize(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        String summary = root.getClass()
            .getSimpleName()
            + (message == null || message.trim()
                .isEmpty() ? "" : ": " + message.trim());
        return summary.length() <= 240 ? summary : summary.substring(0, 237) + "...";
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0D);
    }
}
