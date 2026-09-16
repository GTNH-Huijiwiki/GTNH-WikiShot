package dev.wikishot.client.render;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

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

    static RenderedImage fromRgba(ByteBuffer pixels, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int visible = 0;
        int transparent = 0;
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        Set<Integer> colors = new HashSet<>();
        for (int sourceY = 0; sourceY < height; sourceY++) {
            int targetY = height - 1 - sourceY;
            for (int x = 0; x < width; x++) {
                int offset = (sourceY * width + x) * 4;
                int red = pixels.get(offset) & 255;
                int green = pixels.get(offset + 1) & 255;
                int blue = pixels.get(offset + 2) & 255;
                int alpha = pixels.get(offset + 3) & 255;
                if (alpha == 0) {
                    transparent++;
                    red = green = blue = 0;
                } else {
                    visible++;
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, targetY);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, targetY);
                    if (alpha < 255) {
                        red = unpremultiply(red, alpha);
                        green = unpremultiply(green, alpha);
                        blue = unpremultiply(blue, alpha);
                    }
                    if (colors.size() < 4096) colors.add(red << 16 | green << 8 | blue);
                }
                image.setRGB(x, targetY, alpha << 24 | red << 16 | green << 8 | blue);
            }
        }
        return new RenderedImage(image, visible, transparent, colors.size(), minX, minY, maxX, maxY);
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
