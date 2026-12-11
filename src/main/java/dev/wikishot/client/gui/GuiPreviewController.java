package dev.wikishot.client.gui;

import java.io.File;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.world.World;

import dev.wikishot.WikiShot;
import dev.wikishot.client.export.ExportResult;
import dev.wikishot.client.export.ExportService;
import dev.wikishot.client.export.SilhouetteCameraCalibrator;
import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.PreviewQualityPolicy;
import dev.wikishot.client.gui.contract.PreviewRequest;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.PreviewRenderTarget;
import dev.wikishot.client.render.RenderEnvironmentGate;

/** Owns one selected subject session and one persistent preview target for the lifetime of the GUI. */
final class GuiPreviewController implements AutoCloseable {

    enum State {
        IDLE,
        PENDING,
        READY,
        ERROR,
        CLOSED
    }

    private static final PreviewQualityPolicy DEFAULT_QUALITY = PreviewQualityPolicy.balanced();
    private static final int DEFAULT_LONG_EDGE = 512;
    private static final int SLOW_FRAME_THRESHOLD = 3;

    private final PreviewRenderTarget target = new PreviewRenderTarget();
    private final SilhouetteCameraCalibrator calibrator = new SilhouetteCameraCalibrator();
    private final SilhouetteCameraCalibrator exportCalibrator = new SilhouetteCameraCalibrator();
    private final ExportService exportService = new ExportService(Minecraft.getMinecraft());
    private State state = State.IDLE;
    private RenderModule module;
    private RenderSubjectDescriptor subject;
    private RenderSubjectSession session;
    private PreviewRequest request;
    private CameraState resolvedCamera;
    private long revision;
    private long inputRevision = Long.MIN_VALUE;
    private long atlasRevision = Long.MIN_VALUE;
    private World sessionWorld;
    private long renderNanos;
    private String errorSummary = "";
    private boolean allowSilhouetteProbe;
    private int adaptiveLongEdge = DEFAULT_LONG_EDGE;
    private int consecutiveSlowFrames;
    private long nextInteractiveFrameNanos;
    private File lastExportOutput;

    void synchronize(RenderModule selectedModule, RenderSubjectDescriptor selectedSubject,
        dev.wikishot.client.gui.contract.CameraInteractionState camera, OutputSettings output, long settingsRevision,
        boolean allowSilhouetteProbe) {
        if (state == State.CLOSED) return;
        String oldSubject = subject == null ? "" : subject.id;
        String newSubject = selectedSubject == null ? "" : selectedSubject.id;
        long oldContentRevision = subject == null ? -1L : subject.contentRevision;
        long newContentRevision = selectedSubject == null ? -1L : selectedSubject.contentRevision;
        long currentAtlas = WikiShotGuiController.INSTANCE.atlasRevision();
        World currentWorld = Minecraft.getMinecraft().theWorld;
        boolean selectionChanged = module != selectedModule || !oldSubject.equals(newSubject)
            || oldContentRevision != newContentRevision
            || atlasRevision != currentAtlas
            || sessionWorld != currentWorld;
        if (!selectionChanged && inputRevision == settingsRevision) return;

        if (selectionChanged) {
            atlasRevision = currentAtlas;
            sessionWorld = currentWorld;
            closeSession();
            calibrator.clear();
            exportCalibrator.clear();
            adaptiveLongEdge = DEFAULT_LONG_EDGE;
            consecutiveSlowFrames = 0;
            nextInteractiveFrameNanos = 0L;
        }
        module = selectedModule;
        subject = selectedSubject;
        inputRevision = settingsRevision;
        this.allowSilhouetteProbe = allowSilhouetteProbe;
        errorSummary = "";
        resolvedCamera = null;
        renderNanos = 0L;
        revision++;
        if (module == null || subject == null || currentWorld == null) {
            request = null;
            state = State.IDLE;
            return;
        }
        request = new PreviewRequest(revision, module.descriptor().id, subject.id, camera, output, qualityPolicy());
        state = State.PENDING;
        if (allowSilhouetteProbe) WikiShot.LOG.info(
            "Preview queued: module={}, subject={}, subjectContentRevision={}, revision={}, quality={}x{}",
            request.moduleId,
            request.subjectId,
            selectedSubject.contentRevision,
            request.revision,
            request.renderWidth(),
            request.renderHeight());
    }

    void renderPending() {
        if (state != State.PENDING || request == null) return;
        long now = System.nanoTime();
        long interval = 1_000_000_000L / request.quality.interactiveFramesPerSecond;
        if (!allowSilhouetteProbe && nextInteractiveFrameNanos != 0L
            && now - nextInteractiveFrameNanos < -Math.min(interval / 8L, 1_000_000L)) return;
        // Keep the refresh cadence through ordinary vsync jitter. After a pause, paint the newest input once.
        if (allowSilhouetteProbe || nextInteractiveFrameNanos == 0L || now - nextInteractiveFrameNanos >= interval) {
            nextInteractiveFrameNanos = now;
        }
        nextInteractiveFrameNanos += interval;
        long activeRevision = request.revision;
        long prepareStarted = System.nanoTime();
        try {
            RenderEnvironmentGate.validate(
                Minecraft.getMinecraft(),
                Long.toString(activeRevision),
                "preview",
                request.renderWidth(),
                request.renderHeight(),
                allowSilhouetteProbe);
            if (session == null) session = module.openSession(request.subjectId);
            SilhouetteCameraCalibrator.Calibration calibration = calibrator.resolve(
                request.moduleId,
                request.subjectId,
                session,
                request.camera,
                request.output.width,
                request.output.height,
                activeRevision,
                allowSilhouetteProbe,
                session::renderPreview);
            resolvedCamera = calibration
                .apply(session.resolveCamera(request.camera, request.renderWidth(), request.renderHeight()))
                .withScreenOffset(request.camera.screenOffsetX, request.camera.screenOffsetY);
            long prepareNanos = System.nanoTime() - prepareStarted;
            BackgroundSettings background = request.output.background;
            renderNanos = target.render(
                request.renderWidth(),
                request.renderHeight(),
                background.clearRed(),
                background.clearGreen(),
                background.clearBlue(),
                background.clearAlpha(),
                resolvedCamera,
                session::renderPreview,
                request.moduleId,
                request.subjectId,
                activeRevision);
            state = State.READY;
            observeRenderCost(request, renderNanos);
            if (allowSilhouetteProbe) WikiShot.LOG.info(
                // The screen offsets earn their place here: they are the only camera term that can move the whole
                // subject out of frame while yaw, pitch and zoom stay put, so a log without them cannot tell
                // "framed nothing" apart from "rendered nothing".
                "Preview ready: module={}, subject={}, revision={}, renderer={}, size={}x{}, "
                    + "camera={{yaw={}, pitch={}, orthoHalfHeight={}, screenOffset=({},{}), target=({},{},{})}}, "
                    + "timingsMs={{prepare={}, render={}}}",
                request.moduleId,
                request.subjectId,
                activeRevision,
                session.rendererName(),
                request.renderWidth(),
                request.renderHeight(),
                decimal(resolvedCamera.yaw),
                decimal(resolvedCamera.pitch),
                decimal(resolvedCamera.orthographicHalfHeight),
                decimal(resolvedCamera.screenOffsetX),
                decimal(resolvedCamera.screenOffsetY),
                decimal(resolvedCamera.targetX),
                decimal(resolvedCamera.targetY),
                decimal(resolvedCamera.targetZ),
                millis(prepareNanos),
                millis(renderNanos));
        } catch (VirtualMachineError fatal) {
            WikiShot.LOG.fatal(
                "Preview JVM-level failure: module={}, subject={}, revision={}",
                request.moduleId,
                request.subjectId,
                activeRevision,
                fatal);
            throw fatal;
        } catch (Throwable failure) {
            state = State.ERROR;
            errorSummary = summarize(failure);
            closeSession();
            WikiShot.LOG.error(
                "Preview failed: module={}, subject={}, revision={}, stage=prepare-or-render",
                request.moduleId,
                request.subjectId,
                activeRevision,
                failure);
        }
    }

    /** All variants from a click share one framing, even if the preview has since moved to another subject. */
    String export(RenderModule exportModule, RenderSubjectDescriptor capturedSubject, ExportRequest request,
        List<ExportRequest> variants) {
        if (state == State.CLOSED) return "Preview is closed";
        boolean sameContent = module == exportModule && subject != null
            && subject.id.equals(request.subjectId)
            && subject.contentRevision == capturedSubject.contentRevision;
        SilhouetteCameraCalibrator framing = sameContent ? exportCalibrator : new SilhouetteCameraCalibrator();
        String status = "";
        for (ExportRequest variant : variants) {
            boolean borrow = sameContent && variant.subjectParameters.equals(request.subjectParameters);
            ExportResult result = exportService
                .export(exportModule, variant, borrow ? session : null, framing, "gui-export", "immediate");
            status = result.message;
            if (!result.success) break;
            lastExportOutput = result.output;
        }
        return status;
    }

    void retry() {
        if (state != State.ERROR || request == null) return;
        errorSummary = "";
        state = State.PENDING;
        WikiShot.LOG.info(
            "Preview retry queued: module={}, subject={}, revision={}",
            request.moduleId,
            request.subjectId,
            request.revision);
    }

    State state() {
        return state;
    }

    PreviewRenderTarget target() {
        return target;
    }

    String errorSummary() {
        return errorSummary;
    }

    String rendererName() {
        return session == null ? "" : session.rendererName();
    }

    java.util.List<String> debugLines() {
        return session == null ? java.util.Collections.emptyList() : session.debugLines();
    }

    double renderMilliseconds() {
        return renderNanos / 1_000_000.0D;
    }

    CameraState resolvedCamera() {
        return resolvedCamera;
    }

    File lastExportOutput() {
        return lastExportOutput;
    }

    boolean transparent() {
        return request == null || request.output.background.transparent;
    }

    @Override
    public void close() {
        if (state == State.CLOSED) return;
        closeSession();
        calibrator.clear();
        exportCalibrator.clear();
        target.close();
        state = State.CLOSED;
        WikiShot.LOG.info("GUI preview resources released");
    }

    private void closeSession() {
        if (session == null) return;
        try {
            session.close();
        } catch (RuntimeException failure) {
            WikiShot.LOG.warn("Failed to close preview subject session: {}", session.subjectId(), failure);
        } finally {
            session = null;
        }
    }

    private PreviewQualityPolicy qualityPolicy() {
        return new PreviewQualityPolicy(
            adaptiveLongEdge,
            DEFAULT_QUALITY.interactiveFramesPerSecond,
            DEFAULT_QUALITY.debounceMilliseconds,
            DEFAULT_QUALITY.frameBudgetMilliseconds,
            DEFAULT_QUALITY.allowAutomaticDownscale);
    }

    private void observeRenderCost(PreviewRequest completed, long nanos) {
        if (!completed.quality.allowAutomaticDownscale) return;
        if (nanos / 1_000_000.0D > completed.quality.frameBudgetMilliseconds) consecutiveSlowFrames++;
        else consecutiveSlowFrames = Math.max(0, consecutiveSlowFrames - 1);
        if (consecutiveSlowFrames < SLOW_FRAME_THRESHOLD || adaptiveLongEdge <= 256) return;
        int previous = adaptiveLongEdge;
        adaptiveLongEdge = adaptiveLongEdge > 384 ? 384 : 256;
        consecutiveSlowFrames = 0;
        inputRevision = Long.MIN_VALUE;
        WikiShot.LOG.info(
            "Preview quality reduced after slow frames: subject={}, previousLongEdge={}, newLongEdge={}, lastRenderMs={}",
            completed.subjectId,
            previous,
            adaptiveLongEdge,
            millis(nanos));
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
