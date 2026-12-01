package dev.wikishot.client.render;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.IntBuffer;

import gnu.trove.set.hash.TIntHashSet;

public final class RenderedImage {

    public final BufferedImage image;
    public final int visiblePixels;
    public final int transparentPixels;
    public final int distinctVisibleRgbColors;
    public final int minX;
    public final int minY;
    public final int maxX;
    public final int maxY;

    private RenderedImage(BufferedImage image, int visiblePixels, int transparentPixels, int colors, int minX, int minY,
        int maxX, int maxY) {
        this.image = image;
        this.visiblePixels = visiblePixels;
        this.transparentPixels = transparentPixels;
        this.distinctVisibleRgbColors = colors;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
    }

    /** The shader produces straight ARGB in top-to-bottom order. */
    static RenderedImage fromResolved(IntBuffer pixels, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] argb = ((DataBufferInt) image.getRaster()
            .getDataBuffer()).getData();
        pixels.get(argb);
        return measure(image, argb);
    }

    /** Readback is bottom-up and premultiplied. Round once in premultiplied space before restoring straight RGB. */
    static RenderedImage fromSamples(IntBuffer pixels, int width, int height, int factor) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] argb = ((DataBufferInt) image.getRaster()
            .getDataBuffer()).getData();
        int stride = width * factor;
        int[] rows = factor == 1 ? null : new int[stride * factor];
        for (int y = height - 1; y >= 0; y--) {
            int out = y * width;
            if (factor == 1) {
                pixels.get(argb, out, width);
                for (int i = out; i < out + width; i++) argb[i] = straightArgb(argb[i]);
            } else {
                pixels.get(rows);
                for (int x = 0; x < width; x++) {
                    int offset = x * factor;
                    int averaged = factor == 2 ? averageFour(rows, offset, stride)
                        : averageSquare(rows, offset, stride, factor);
                    argb[out + x] = straightArgb(averaged);
                }
            }
        }
        return measure(image, argb);
    }

    private static int averageFour(int[] rows, int at, int stride) {
        int a = rows[at], b = rows[at + 1], c = rows[at + stride], d = rows[at + stride + 1];
        return averagePair(a, b, c, d) | averagePair(a >>> 8, b >>> 8, c >>> 8, d >>> 8) << 8;
    }

    /** Sum two independent channels in 16-bit lanes, rounding each lane up at half. */
    private static int averagePair(int a, int b, int c, int d) {
        int mask = 0x00ff00ff;
        return (((a & mask) + (b & mask) + (c & mask) + (d & mask) + 0x00020002) >>> 2) & mask;
    }

    private static int averageSquare(int[] rows, int at, int stride, int factor) {
        long count = (long) factor * factor;
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            long sum = count / 2;
            for (int y = 0; y < factor; y++) {
                for (int x = 0; x < factor; x++) sum += (rows[at + y * stride + x] >>> shift) & 255;
            }
            result |= (int) (sum / count) << shift;
        }
        return result;
    }

    private static int straightArgb(int argb) {
        int alpha = argb >>> 24;
        if (alpha == 0) return 0;
        if (alpha == 255) return argb;
        return alpha << 24 | unpremultiply((argb >>> 16) & 255, alpha) << 16
            | unpremultiply((argb >>> 8) & 255, alpha) << 8
            | unpremultiply(argb & 255, alpha);
    }

    private static RenderedImage measure(BufferedImage image, int[] argb) {
        int width = image.getWidth();
        int height = image.getHeight();
        int visible = 0;
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        TIntHashSet colors = new TIntHashSet();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = argb[y * width + x];
                if ((pixel >>> 24) == 0) continue;
                visible++;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = y;
                if (colors.size() < 4096) colors.add(pixel & 0x00ffffff);
            }
        }
        return new RenderedImage(image, visible, argb.length - visible, colors.size(), minX, minY, maxX, maxY);
    }

    public boolean hasUsefulAlpha() {
        return visiblePixels > 0 && transparentPixels > 0;
    }

    public boolean hasUsefulTextureDiversity() {
        return distinctVisibleRgbColors >= 16;
    }

    private static int unpremultiply(int component, int alpha) {
        return Math.min(255, (component * 255 + alpha / 2) / alpha);
    }
}
