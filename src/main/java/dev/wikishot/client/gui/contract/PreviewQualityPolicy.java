package dev.wikishot.client.gui.contract;

/** Scheduler limits only; modules remain responsible for semantic LOD and culling. */
public final class PreviewQualityPolicy {

    public final int maximumLongEdge;
    public final int interactiveFramesPerSecond;
    public final int debounceMilliseconds;
    public final double frameBudgetMilliseconds;
    public final boolean allowAutomaticDownscale;

    public PreviewQualityPolicy(int maximumLongEdge, int interactiveFramesPerSecond, int debounceMilliseconds,
        double frameBudgetMilliseconds, boolean allowAutomaticDownscale) {
        if (maximumLongEdge < 64 || maximumLongEdge > 4096) {
            throw new IllegalArgumentException("Preview long edge must be between 64 and 4096");
        }
        if (interactiveFramesPerSecond < 1 || interactiveFramesPerSecond > 60) {
            throw new IllegalArgumentException("Preview FPS must be between 1 and 60");
        }
        if (debounceMilliseconds < 0 || debounceMilliseconds > 2000) {
            throw new IllegalArgumentException("Preview debounce must be between 0 and 2000 milliseconds");
        }
        Contracts.requireFinite(frameBudgetMilliseconds, "preview frame budget");
        if (frameBudgetMilliseconds <= 0.0D || frameBudgetMilliseconds > 1000.0D) {
            throw new IllegalArgumentException("Preview frame budget must be between 0 and 1000 milliseconds");
        }
        this.maximumLongEdge = maximumLongEdge;
        this.interactiveFramesPerSecond = interactiveFramesPerSecond;
        this.debounceMilliseconds = debounceMilliseconds;
        this.frameBudgetMilliseconds = frameBudgetMilliseconds;
        this.allowAutomaticDownscale = allowAutomaticDownscale;
    }

    public static PreviewQualityPolicy balanced() {
        return new PreviewQualityPolicy(512, 60, 50, 16.0D, true);
    }

    public int previewWidth(OutputSettings output) {
        return dimensions(output)[0];
    }

    public int previewHeight(OutputSettings output) {
        return dimensions(output)[1];
    }

    private int[] dimensions(OutputSettings output) {
        if (output == null) throw new IllegalArgumentException("Output settings are required");
        int longEdge = Math.min(maximumLongEdge, Math.max(output.width, output.height));
        if (output.width >= output.height) {
            return new int[] { longEdge, Math.max(1, (int) Math.round(longEdge / output.aspectRatio())) };
        }
        return new int[] { Math.max(1, (int) Math.round(longEdge * output.aspectRatio())), longEdge };
    }
}
