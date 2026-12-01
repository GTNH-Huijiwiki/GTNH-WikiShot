package dev.wikishot.client.export;

import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OffscreenRenderRequest;
import dev.wikishot.client.render.OffscreenRenderer;
import dev.wikishot.client.render.RenderCallback;

/** Corrects collision-box framing using the native renderer's measured alpha silhouette. */
public final class SilhouetteCameraCalibrator {

    private static final int PROBE_LONG_EDGE = 256;
    private static final int MAX_PASSES = 2;
    private static final int ALPHA_THRESHOLD = 8;
    private static final double TARGET_OCCUPANCY = 0.76D;
    private final Map<Key, Calibration> cache = new HashMap<>();

    public Calibration resolve(String moduleId, String subjectId, RenderSubjectSession session,
        CameraInteractionState requested, int outputWidth, int outputHeight, long revision, boolean allowProbe) {
        return resolve(
            moduleId,
            subjectId,
            session,
            requested,
            outputWidth,
            outputHeight,
            revision,
            allowProbe,
            session::render);
    }

    public Calibration resolve(String moduleId, String subjectId, RenderSubjectSession session,
        CameraInteractionState requested, int outputWidth, int outputHeight, long revision, boolean allowProbe,
        RenderCallback draw) {
        Key key = new Key(moduleId, subjectId, requested, outputWidth, outputHeight);
        Calibration existing = cache.get(key);
        if (existing != null) return existing;
        if (!allowProbe) return Calibration.IDENTITY;
        try {
            Calibration measured = calibrate(
                moduleId,
                subjectId,
                session,
                requested,
                outputWidth,
                outputHeight,
                revision,
                draw);
            cache.put(key, measured);
            return measured;
        } catch (VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            WikiShot.LOG.warn(
                "Silhouette auto-frame failed; using bounds fallback: module={}, subject={}, revision={}",
                moduleId,
                subjectId,
                revision,
                failure);
            cache.put(key, Calibration.IDENTITY);
            return Calibration.IDENTITY;
        }
    }

    public void clear() {
        cache.clear();
    }

    private Calibration calibrate(String moduleId, String subjectId, RenderSubjectSession session,
        CameraInteractionState requested, int outputWidth, int outputHeight, long revision, RenderCallback draw)
        throws Exception {
        int[] probeSize = probeSize(outputWidth, outputHeight);
        CameraInteractionState neutral = neutralCamera(requested);
        CameraState baseline = session.resolveCamera(neutral, probeSize[0], probeSize[1]);
        CameraState adjusted = baseline;
        int completedPasses = 0;
        Silhouette last = null;
        try (OffscreenRenderer.Frames frames = new OffscreenRenderer.Frames()) {
            for (int pass = 0; pass < MAX_PASSES; pass++) {
                String runId = revision + "-" + pass;
                IntBuffer pixels = frames.renderProbe(
                    new OffscreenRenderRequest(probeSize[0], probeSize[1], adjusted, "autoframe", runId),
                    draw);
                last = Silhouette.measure(pixels, probeSize[0], probeSize[1]);
                if (!last.valid) break;
                adjusted = correct(adjusted, probeSize[0], probeSize[1], last);
                completedPasses++;
                if (last.acceptable()) break;
            }
        }
        if (last == null || !last.valid) {
            WikiShot.LOG.info(
                "Silhouette auto-frame fallback: module={}, subject={}, revision={}, reason=no-visible-pixels",
                moduleId,
                subjectId,
                revision);
            return Calibration.IDENTITY;
        }
        Calibration result = new Calibration(
            adjusted.targetX - baseline.targetX,
            adjusted.targetY - baseline.targetY,
            adjusted.targetZ - baseline.targetZ,
            adjusted.orthographicHalfHeight / baseline.orthographicHalfHeight);
        WikiShot.LOG.info(
            "Silhouette auto-frame ready: module={}, subject={}, revision={}, probe={}x{}, passes={}, "
                + "silhouette=[{},{}]-[{},{}], visible={}, correction={{target=({},{},{}), scale={}}}",
            moduleId,
            subjectId,
            revision,
            probeSize[0],
            probeSize[1],
            completedPasses,
            last.minX,
            last.minY,
            last.maxX,
            last.maxY,
            last.visible,
            decimal(result.targetX),
            decimal(result.targetY),
            decimal(result.targetZ),
            decimal(result.scale));
        return result;
    }

    private static CameraState correct(CameraState camera, int width, int height, Silhouette silhouette) {
        double occupiedWidth = (double) silhouette.width() / width;
        double occupiedHeight = (double) silhouette.height() / height;
        double scale = clamp(Math.max(occupiedWidth, occupiedHeight) / TARGET_OCCUPANCY, 0.50D, 2.00D);
        if (silhouette.touchesEdge()) scale = Math.max(scale, 1.80D);
        double centerX = ((silhouette.minX + silhouette.maxX + 1.0D) * 0.5D - width * 0.5D) / width;
        double centerY = ((silhouette.minY + silhouette.maxY + 1.0D) * 0.5D - height * 0.5D) / height;
        double yaw = Math.toRadians(camera.yaw);
        double pitch = Math.toRadians(camera.pitch);
        double rightX = Math.cos(yaw);
        double rightZ = Math.sin(yaw);
        double upX = Math.sin(pitch) * Math.sin(yaw);
        double upY = Math.cos(pitch);
        double upZ = -Math.sin(pitch) * Math.cos(yaw);
        double halfWidth = camera.orthographicHalfHeight * (double) width / height;
        double horizontalShift = centerX * 2.0D * halfWidth;
        double verticalShift = -centerY * 2.0D * camera.orthographicHalfHeight;
        return CameraState.orthographic(
            camera.targetX + rightX * horizontalShift + upX * verticalShift,
            camera.targetY + upY * verticalShift,
            camera.targetZ + rightZ * horizontalShift + upZ * verticalShift,
            camera.yaw,
            camera.pitch,
            camera.distance,
            camera.orthographicHalfHeight * scale,
            camera.nearPlane,
            camera.farPlane);
    }

    private static int[] probeSize(int width, int height) {
        if (width >= height) {
            return new int[] { PROBE_LONG_EDGE,
                Math.max(8, (int) Math.round(PROBE_LONG_EDGE * (double) height / width)) };
        }
        return new int[] { Math.max(8, (int) Math.round(PROBE_LONG_EDGE * (double) width / height)), PROBE_LONG_EDGE };
    }

    private static CameraInteractionState neutralCamera(CameraInteractionState camera) {
        return new CameraInteractionState(
            camera.projection,
            camera.azimuth,
            camera.elevation,
            camera.roll,
            1.0D,
            1.0D,
            camera.fieldOfView,
            0.0D,
            0.0D,
            0.0D);
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    public static final class Calibration {

        static final Calibration IDENTITY = new Calibration(0.0D, 0.0D, 0.0D, 1.0D);
        final double targetX;
        final double targetY;
        final double targetZ;
        final double scale;

        private Calibration(double targetX, double targetY, double targetZ, double scale) {
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetZ = targetZ;
            this.scale = scale;
        }

        public CameraState apply(CameraState camera) {
            if (this == IDENTITY) return camera;
            return CameraState.orthographic(
                camera.targetX + targetX,
                camera.targetY + targetY,
                camera.targetZ + targetZ,
                camera.yaw,
                camera.pitch,
                camera.distance,
                camera.orthographicHalfHeight * scale,
                camera.nearPlane,
                camera.farPlane);
        }
    }

    private static final class Key {

        private final String moduleId;
        private final String subjectId;
        private final int azimuth;
        private final int elevation;
        private final int aspect;

        private Key(String moduleId, String subjectId, CameraInteractionState camera, int width, int height) {
            this.moduleId = moduleId;
            this.subjectId = subjectId;
            azimuth = Float.floatToIntBits(camera.azimuth);
            elevation = Float.floatToIntBits(camera.elevation);
            aspect = (int) Math.round((double) width / height * 10000.0D);
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof Key other)) return false;
            return azimuth == other.azimuth && elevation == other.elevation
                && aspect == other.aspect
                && moduleId.equals(other.moduleId)
                && subjectId.equals(other.subjectId);
        }

        @Override
        public int hashCode() {
            int result = moduleId.hashCode();
            result = 31 * result + subjectId.hashCode();
            result = 31 * result + azimuth;
            result = 31 * result + elevation;
            return 31 * result + aspect;
        }
    }

    static final class Silhouette {

        final boolean valid;
        final int minX;
        final int minY;
        final int maxX;
        final int maxY;
        private final int imageWidth;
        private final int imageHeight;
        private final int visible;

        private Silhouette(boolean valid, int minX, int minY, int maxX, int maxY, int imageWidth, int imageHeight,
            int visible) {
            this.valid = valid;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
            this.imageWidth = imageWidth;
            this.imageHeight = imageHeight;
            this.visible = visible;
        }

        static Silhouette measure(IntBuffer bottomUp, int width, int height) {
            int[] columns = new int[width];
            int[] rows = new int[height];
            int visible = 0;
            for (int y = height - 1; y >= 0; y--) {
                for (int x = 0; x < width; x++) {
                    if ((bottomUp.get() >>> 24) <= ALPHA_THRESHOLD) continue;
                    columns[x]++;
                    rows[y]++;
                    visible++;
                }
            }
            if (visible < 16) return new Silhouette(false, 0, 0, 0, 0, width, height, visible);
            int trim = Math.max(0, visible / 500);
            int minX = quantileLow(columns, trim);
            int maxX = quantileHigh(columns, trim);
            int minY = quantileLow(rows, trim);
            int maxY = quantileHigh(rows, trim);
            return new Silhouette(true, minX, minY, maxX, maxY, width, height, visible);
        }

        int width() {
            return maxX - minX + 1;
        }

        int height() {
            return maxY - minY + 1;
        }

        boolean acceptable() {
            double occupancy = Math.max((double) width() / imageWidth, (double) height() / imageHeight);
            double centerX = Math.abs((minX + maxX + 1.0D) * 0.5D / imageWidth - 0.5D);
            double centerY = Math.abs((minY + maxY + 1.0D) * 0.5D / imageHeight - 0.5D);
            return occupancy >= 0.70D && occupancy <= 0.82D && centerX <= 0.025D && centerY <= 0.025D;
        }

        boolean touchesEdge() {
            return minX <= 1 || minY <= 1 || maxX >= imageWidth - 2 || maxY >= imageHeight - 2;
        }

        private static int quantileLow(int[] histogram, int trim) {
            int seen = 0;
            for (int index = 0; index < histogram.length; index++) {
                seen += histogram[index];
                if (seen > trim) return index;
            }
            return 0;
        }

        private static int quantileHigh(int[] histogram, int trim) {
            int seen = 0;
            for (int index = histogram.length - 1; index >= 0; index--) {
                seen += histogram[index];
                if (seen > trim) return index;
            }
            return histogram.length - 1;
        }
    }
}
