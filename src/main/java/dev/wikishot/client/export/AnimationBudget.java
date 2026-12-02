package dev.wikishot.client.export;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Encodes an animation within the size limit. A loop is written lossless at the picture's size when that fits;
 * otherwise it gives up pixel accuracy, then halves the resolution, keeping every frame: smooth movement matters more
 * than a sharp picture. There are two sizes only, the picture's own and 512, so animations are shown at one of two
 * known sizes. Frames are only dropped once the smaller one is still too large at the lowest quality; with fewer
 * frames to pay for, quality starts high again. The loop keeps its length however many are left.
 */
final class AnimationBudget {

    /** No animation is written larger than this, in bytes. */
    static final int MAX_BYTES = 1_000_000;

    private static final class Step {

        /** The lossy quality, or a negative number for lossless. */
        final float quality;
        /** The longest side of the written picture, never larger than the frames themselves. */
        final int side;
        final int maxFrames;

        Step(float quality, int side, int maxFrames) {
            this.quality = quality;
            this.side = side;
            this.maxFrames = maxFrames;
        }
    }

    private static final int ORIGINAL = Integer.MAX_VALUE;
    private static final int REDUCED = 512;
    /** As many frames as a recording has. */
    private static final int ALL = AnimationRecorder.MAX_FRAMES;

    private static final Step[] STEPS = { new Step(-1.0F, ORIGINAL, ALL), new Step(0.85F, ORIGINAL, ALL),
        new Step(0.8F, ORIGINAL, ALL), new Step(0.8F, REDUCED, ALL), new Step(0.7F, REDUCED, ALL),
        new Step(0.6F, REDUCED, ALL), new Step(0.5F, REDUCED, ALL), new Step(0.4F, REDUCED, ALL),
        new Step(0.3F, REDUCED, ALL), new Step(0.8F, REDUCED, 30), new Step(0.6F, REDUCED, 30),
        new Step(0.8F, REDUCED, 24), new Step(0.6F, REDUCED, 24), new Step(0.8F, REDUCED, 16),
        new Step(0.6F, REDUCED, 16), new Step(0.4F, REDUCED, 16), new Step(0.4F, REDUCED, 12),
        new Step(0.3F, REDUCED, 12), new Step(0.3F, REDUCED, 8) };

    static final class Fitted {

        final byte[] file;
        final String summary;

        private Fitted(byte[] file, String summary) {
            this.file = file;
            this.summary = summary;
        }
    }

    private AnimationBudget() {}

    /** The first encoding that fits, or {@code null} when every frame is the same picture. */
    static Fitted fit(List<BufferedImage> frames, int frameMillis) throws IOException {
        int smallest = Integer.MAX_VALUE;
        for (Step step : STEPS) {
            int every = (frames.size() + step.maxFrames - 1) / step.maxFrames;
            List<BufferedImage> kept = new ArrayList<>();
            List<Integer> millis = new ArrayList<>();
            // Frames of one state are one instance, so each is scaled once.
            Map<BufferedImage, BufferedImage> scaled = new IdentityHashMap<>();
            for (int index = 0; index < frames.size(); index += every) {
                BufferedImage frame = frames.get(index);
                if (Math.max(frame.getWidth(), frame.getHeight()) > step.side) {
                    frame = scaled.computeIfAbsent(frame, source -> shrink(source, step.side));
                }
                kept.add(frame);
                millis.add(Math.min(every, frames.size() - index) * frameMillis);
            }
            float quality = step.quality;
            byte[] file = WebpAnimation.encode(
                kept,
                millis,
                quality < 0.0F ? ImageFileWriter::losslessWebp : image -> ImageFileWriter.lossyWebp(image, quality));
            if (file == null) {
                // Only the original, full sequence can establish that the picture is still. A different sampling
                // interval may retain a change that a previous reduction dropped.
                if (step == STEPS[0]) return null;
                continue;
            }
            if (file.length <= MAX_BYTES) {
                return new Fitted(
                    file,
                    "encoding=" + (quality < 0.0F ? "lossless" : "lossy" + Math.round(quality * 100.0F))
                        + ", keptFrames="
                        + kept.size()
                        + ", size="
                        + kept.get(0)
                            .getWidth()
                        + "x"
                        + kept.get(0)
                            .getHeight());
            }
            smallest = Math.min(smallest, file.length);
        }
        throw new IOException("Animation does not fit in " + MAX_BYTES + " bytes, smallest was " + smallest);
    }

    /**
     * The picture with its longest side at {@code side}. It is halved while that stays large enough, because one large
     * step would skip pixels and turn block edges into noise.
     */
    private static BufferedImage shrink(BufferedImage source, int side) {
        double factor = (double) side / Math.max(source.getWidth(), source.getHeight());
        int width = Math.max(1, (int) Math.round(source.getWidth() * factor));
        int height = Math.max(1, (int) Math.round(source.getHeight() * factor));
        BufferedImage current = source;
        while (current.getWidth() >= width * 2 && current.getHeight() >= height * 2) {
            current = draw(
                current,
                current.getWidth() / 2,
                current.getHeight() / 2,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        }
        if (current.getWidth() == width && current.getHeight() == height) return current;
        return draw(current, width, height, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height, Object interpolation) {
        // Premultiplied, so the colour behind transparent pixels does not bleed into the edges.
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }
}
