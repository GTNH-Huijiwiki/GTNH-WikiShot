package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds an animated WebP, lossless or lossy as its frame encoder is. The encoding library only writes still pictures,
 * so the container is written here: RIFF/WEBP, VP8X, ANIM and one ANMF per frame, each holding the image chunk of a
 * still. The way of writing the container is ported from GTNH-Dumper's {@code WebpAnimation}.
 *
 * <p>
 * Identical neighbouring frames become one longer frame. A later frame covers only the rectangle around what changed,
 * and where drawing over the previous frame gives the same picture it holds just the changed pixels, the rest of the
 * rectangle left transparent. Textures that animate all over a large structure change scattered pixels in a large
 * rectangle, and this is several times smaller than rewriting it.
 * </p>
 *
 * <p>
 * Drawing over is exact where every changed pixel is opaque or lands on empty canvas. A half transparent pixel on an
 * anti-aliased outline, next to empty space and with its coverage unchanged, keeps what the canvas has rather than
 * forcing the whole rectangle to be rewritten. Inside a shape a half transparent pixel may only be left like that when
 * the difference to be seen is small and such pixels are a handful, as where a texture flickers behind a pane. A
 * translucent effect that moves changes far more than that, and is written whole. Neither kind can add up: every frame
 * measures against what the canvas still shows.
 * </p>
 */
final class WebpAnimation {

    /** Encodes one picture as a still WebP file. */
    interface StillEncoder {

        byte[] encode(BufferedImage image) throws IOException;
    }

    private static final class Frame {

        final int[] pixels;
        int millis;

        Frame(int[] pixels, int millis) {
            this.pixels = pixels;
            this.millis = millis;
        }
    }

    /** One stored frame: where it goes, how it combines with the canvas, and its encoded picture. */
    private static final class Patch {

        final int left;
        final int top;
        final int width;
        final int height;
        final boolean drawnOver;
        final byte[] still;
        int millis;

        Patch(int left, int top, int width, int height, boolean drawnOver, byte[] still, int millis) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.drawnOver = drawnOver;
            this.still = still;
            this.millis = millis;
        }
    }

    /** How much a half transparent pixel's alpha may differ and still count as the same coverage. */
    private static final int SAME_COVERAGE = 2;
    /** The largest difference, as drawn on any background, a pixel inside a shape may be left wrong by. */
    private static final int FAINT_DIFFERENCE = 48;
    /** At most one pixel in this many may be left wrong inside shapes at any moment. */
    private static final int FAINT_SHARE = 2000;

    private WebpAnimation() {}

    /**
     * The animated file, or {@code null} when every frame is the same picture.
     *
     * @param millis how long each of the images shows
     */
    static byte[] encode(List<BufferedImage> images, List<Integer> millis, StillEncoder encoder) throws IOException {
        int width = images.get(0)
            .getWidth();
        int height = images.get(0)
            .getHeight();
        List<Frame> frames = new ArrayList<>();
        for (int index = 0; index < images.size(); index++) {
            BufferedImage image = images.get(index);
            int frameMillis = millis.get(index);
            int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
            for (int i = 0; i < pixels.length; i++) if ((pixels[i] >>> 24) == 0) pixels[i] = 0;
            Frame last = frames.isEmpty() ? null : frames.get(frames.size() - 1);
            if (last != null && Arrays.equals(last.pixels, pixels)) last.millis += frameMillis;
            else frames.add(new Frame(pixels, frameMillis));
        }
        if (frames.size() == 1) return null;

        List<Patch> patches = new ArrayList<>();
        // What the frames written so far show. The first one covers it all, which also restarts each loop cleanly.
        int[] canvas = frames.get(0).pixels.clone();
        patches.add(
            new Patch(
                0,
                0,
                width,
                height,
                false,
                encoder.encode(picture(canvas, width, 0, 0, width, height)),
                frames.get(0).millis));
        for (int index = 1; index < frames.size(); index++) {
            Frame frame = frames.get(index);
            Patch patch = patch(canvas, frame, width, height, encoder);
            if (patch == null) patches.get(patches.size() - 1).millis += frame.millis;
            else patches.add(patch);
        }
        if (patches.size() == 1) return null;
        return container(width, height, patches);
    }

    /** What takes the canvas to the frame, which it updates; {@code null} when nothing needs writing. */
    private static Patch patch(int[] canvas, Frame frame, int width, int height, StillEncoder encoder)
        throws IOException {
        int[] next = frame.pixels;
        boolean[] changed = new boolean[next.length];
        List<Integer> faint = new ArrayList<>();
        int faintLimit = next.length / FAINT_SHARE;
        boolean canDrawOver = true;
        for (int at = 0; at < next.length; at++) {
            if (next[at] == canvas[at]) continue;
            int alpha = next[at] >>> 24;
            int before = canvas[at] >>> 24;
            if (alpha > 0 && alpha < 255 && Math.abs(alpha - before) <= SAME_COVERAGE) {
                if (bordersEmpty(next, at, width, height)) continue;
                if (faint.size() <= faintLimit && difference(next[at], canvas[at]) <= FAINT_DIFFERENCE) {
                    faint.add(at);
                    continue;
                }
            }
            changed[at] = true;
            canDrawOver &= alpha == 255 || before == 0;
        }
        // Too many to leave, or the rectangle is rewritten anyway: then they are changes like any other.
        if (!canDrawOver || faint.size() > faintLimit) {
            for (int at : faint) changed[at] = true;
            canDrawOver &= faint.isEmpty();
        }
        int count = 0;
        int left = width;
        int top = height;
        int right = 0;
        int bottom = 0;
        for (int at = 0; at < next.length; at++) {
            if (!changed[at]) continue;
            count++;
            int x = at % width;
            int y = at / width;
            left = Math.min(left, x);
            top = Math.min(top, y);
            right = Math.max(right, x + 1);
            bottom = Math.max(bottom, y + 1);
        }
        if (count == 0) return null;
        // The format only has even offsets.
        left &= ~1;
        top &= ~1;
        int boxWidth = right - left;
        int boxHeight = bottom - top;

        byte[] over = null;
        if (canDrawOver) {
            int[] only = new int[next.length];
            for (int at = 0; at < next.length; at++) if (changed[at]) only[at] = next[at];
            over = encoder.encode(picture(only, width, left, top, boxWidth, boxHeight));
        }
        // With under half of the rectangle changed, writing all of it is not worth an encoding to find out.
        byte[] whole = null;
        if (over == null || count * 2 > boxWidth * boxHeight) {
            whole = encoder.encode(picture(next, width, left, top, boxWidth, boxHeight));
        }
        boolean drawnOver = over != null && (whole == null || over.length < whole.length);
        if (drawnOver) {
            for (int at = 0; at < next.length; at++) if (changed[at]) canvas[at] = next[at];
        } else {
            for (int y = top; y < bottom; y++) {
                System.arraycopy(next, y * width + left, canvas, y * width + left, boxWidth);
            }
        }
        return new Patch(left, top, boxWidth, boxHeight, drawnOver, drawnOver ? over : whole, frame.millis);
    }

    /** Whether one of the four neighbours is fully transparent. */
    private static boolean bordersEmpty(int[] pixels, int at, int width, int height) {
        int x = at % width;
        int y = at / width;
        return x > 0 && pixels[at - 1] >>> 24 == 0 || x < width - 1 && pixels[at + 1] >>> 24 == 0
            || y > 0 && pixels[at - width] >>> 24 == 0
            || y < height - 1 && pixels[at + width] >>> 24 == 0;
    }

    /** How far apart two half transparent pixels look: the largest difference of their alpha-weighted channels. */
    private static int difference(int one, int two) {
        int largest = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int a = ((one >> shift) & 255) * (one >>> 24);
            int b = ((two >> shift) & 255) * (two >>> 24);
            largest = Math.max(largest, Math.abs(a - b) / 255);
        }
        return largest;
    }

    private static BufferedImage picture(int[] pixels, int stride, int left, int top, int width, int height) {
        BufferedImage picture = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        picture.setRGB(0, 0, width, height, pixels, top * stride + left, stride);
        return picture;
    }

    private static byte[] container(int width, int height, List<Patch> patches) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        header.write(0x10 | 0x02); // alpha and animation
        header.write(0);
        header.write(0);
        header.write(0);
        int24(header, width - 1);
        int24(header, height - 1);
        chunk(body, "VP8X", header.toByteArray());
        chunk(body, "ANIM", new byte[] { 0, 0, 0, 0, 0, 0 }); // transparent background, loops forever

        for (Patch patch : patches) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            int24(data, patch.left / 2);
            int24(data, patch.top / 2);
            int24(data, patch.width - 1);
            int24(data, patch.height - 1);
            int24(data, patch.millis);
            // Blended over the canvas, or replacing that rectangle of it; nothing is cleared afterwards either way.
            data.write(patch.drawnOver ? 0x00 : 0x02);
            copyImageChunks(patch.still, data);
            chunk(body, "ANMF", data.toByteArray());
        }

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        ascii(file, "RIFF");
        int32(file, body.size() + 4);
        ascii(file, "WEBP");
        body.writeTo(file);
        return file.toByteArray();
    }

    /** The image data chunks of a still file ({@code VP8L}, or {@code ALPH} with {@code VP8 }), copied as they are. */
    private static void copyImageChunks(byte[] still, ByteArrayOutputStream target) throws IOException {
        boolean found = false;
        for (int at = 12; at + 8 <= still.length;) {
            String type = new String(still, at, 4, StandardCharsets.US_ASCII);
            int size = (still[at + 4] & 255) | (still[at + 5] & 255) << 8
                | (still[at + 6] & 255) << 16
                | (still[at + 7] & 255) << 24;
            int padded = size + (size & 1);
            if (type.equals("VP8L") || type.equals("VP8 ") || type.equals("ALPH")) {
                target.write(still, at, 8 + padded);
                found |= !type.equals("ALPH");
            }
            at += 8 + padded;
        }
        if (!found) throw new IOException("No image chunk in an encoded WebP frame");
    }

    private static void chunk(ByteArrayOutputStream target, String type, byte[] data) throws IOException {
        ascii(target, type);
        int32(target, data.length);
        target.write(data);
        if ((data.length & 1) != 0) target.write(0);
    }

    private static void ascii(ByteArrayOutputStream target, String text) {
        for (char c : text.toCharArray()) target.write(c);
    }

    private static void int24(ByteArrayOutputStream target, int value) {
        target.write(value & 255);
        target.write((value >> 8) & 255);
        target.write((value >> 16) & 255);
    }

    private static void int32(ByteArrayOutputStream target, int value) {
        int24(target, value);
        target.write((value >>> 24) & 255);
    }
}
