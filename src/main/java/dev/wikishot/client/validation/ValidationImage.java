package dev.wikishot.client.validation;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

final class ValidationImage {

    final BufferedImage image;
    final int visiblePixels;
    final int transparentPixels;
    final int distinctVisibleRgbColors;
    final int minX;
    final int minY;
    final int maxX;
    final int maxY;

    private ValidationImage(BufferedImage image, int visiblePixels, int transparentPixels, int distinctVisibleRgbColors,
        int minX, int minY, int maxX, int maxY) {
        this.image = image;
        this.visiblePixels = visiblePixels;
        this.transparentPixels = transparentPixels;
        this.distinctVisibleRgbColors = distinctVisibleRgbColors;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
    }

    static ValidationImage fromRgba(ByteBuffer pixels, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int visible = 0;
        int transparent = 0;
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        Set<Integer> visibleRgbColors = new HashSet<>();

        for (int sourceY = 0; sourceY < height; sourceY++) {
            int targetY = height - 1 - sourceY;
            for (int x = 0; x < width; x++) {
                int offset = (sourceY * width + x) * 4;
                int red = pixels.get(offset) & 0xFF;
                int green = pixels.get(offset + 1) & 0xFF;
                int blue = pixels.get(offset + 2) & 0xFF;
                int alpha = pixels.get(offset + 3) & 0xFF;
                if (alpha == 0) {
                    transparent++;
                    red = 0;
                    green = 0;
                    blue = 0;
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
                    if (visibleRgbColors.size() < 4096) {
                        visibleRgbColors.add(red << 16 | green << 8 | blue);
                    }
                }
                image.setRGB(x, targetY, alpha << 24 | red << 16 | green << 8 | blue);
            }
        }
        return new ValidationImage(image, visible, transparent, visibleRgbColors.size(), minX, minY, maxX, maxY);
    }

    boolean hasUsefulAlpha() {
        return visiblePixels > 0 && transparentPixels > 0;
    }

    boolean hasUsefulTextureDiversity() {
        return distinctVisibleRgbColors >= 16;
    }

    private static int unpremultiply(int component, int alpha) {
        return Math.min(255, (component * 255 + alpha / 2) / alpha);
    }
}
