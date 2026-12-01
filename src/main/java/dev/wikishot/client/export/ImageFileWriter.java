package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Arrays;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import com.luciad.imageio.webp.CompressionType;
import com.luciad.imageio.webp.WebPImageReaderSpi;
import com.luciad.imageio.webp.WebPImageWriterSpi;
import com.luciad.imageio.webp.WebPWriteParam;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.ExportFormat;

/** Writes one rendered picture and reads it back before calling it written. */
final class ImageFileWriter {

    private static final int LOSSLESS_METHOD = 4;
    /** Five costs about the time four does and writes a little less; six takes ten times as long. */
    private static final int LOSSY_METHOD = 5;
    private static final int FAST_LOSSY_METHOD = 2;
    /** A structure picture's quality, and what it falls back to when a very large picture is over the limit. */
    private static final float[] STRUCTURE_QUALITIES = { 0.9F, 0.85F, 0.8F, 0.7F, 0.6F };

    private ImageFileWriter() {}

    /** The viewer expects a same-stem WebP, or its prefixed PNG fallback when WebP is unavailable. */
    static File writeSceneCover(BufferedImage image, File scene, boolean fast) throws IOException {
        try {
            return ExportPathResolver.writeCompanion(scene, "", ".webp", file -> writeStructureWebp(image, file, fast));
        } catch (IOException unavailable) {
            WikiShot.LOG.warn("WebP scene cover failed, trying the PNG fallback: {}", unavailable.getMessage());
            return ExportPathResolver.writeCompanion(
                scene,
                "Structures-",
                ".cover.png",
                file -> writeAndVerify(image, ExportFormat.PNG, file));
        }
    }

    static void writeAndVerify(BufferedImage image, ExportFormat format, File output) throws IOException {
        if (format == ExportFormat.WEBP) {
            // Nothing touches the WebP library unless WebP is asked for: it targets Java 11, and a Java 8 game
            // must still be able to export PNG.
            try {
                WebP.writeAndVerify(image, output);
            } catch (LinkageError unavailable) {
                throw new IOException(
                    "WebP export is unavailable on this runtime (needs Java 11+ and Kotlin stdlib); export PNG instead",
                    unavailable);
            }
            return;
        }
        if (format != ExportFormat.PNG) throw new IllegalArgumentException("Not a picture format: " + format);
        // The File overload can delete the destination first. Keep the reserved main file in place.
        try (OutputStream stream = Files.newOutputStream(output.toPath())) {
            if (!ImageIO.write(image, "png", stream)) throw new IOException("No PNG writer is available");
        }
        verifySize(ImageIO.read(output), image, output);
    }

    /**
     * Writes a picture of a block structure as lossy WebP, which is a fraction of the lossless size and hardly differs
     * to the eye. Transparency stays exact.
     */
    static void writeStructureWebp(BufferedImage image, File output, boolean fast) throws IOException {
        byte[] file = null;
        for (float quality : STRUCTURE_QUALITIES) {
            file = webpBytes(image, quality, fast ? FAST_LOSSY_METHOD : LOSSY_METHOD, 1);
            if (file.length <= AnimationBudget.MAX_BYTES) break;
        }
        Files.write(output.toPath(), file);
        try {
            WebP.verifyReadable(image, output);
        } catch (LinkageError unavailable) {
            throw new IOException(
                "WebP export is unavailable on this runtime (needs Java 11+ and Kotlin stdlib); export PNG instead",
                unavailable);
        }
    }

    /** One picture as a still lossless WebP file, for an animation to take its image chunk from. */
    static byte[] losslessWebp(BufferedImage image) throws IOException {
        return webpBytes(image, -1.0F, LOSSLESS_METHOD, 0);
    }

    /** The same, lossy at {@code quality} between 0 and 1. The alpha channel stays exact. */
    static byte[] lossyWebp(BufferedImage image, float quality) throws IOException {
        return webpBytes(image, quality, LOSSY_METHOD, 0);
    }

    private static byte[] webpBytes(BufferedImage image, float quality, int method, int threadLevel)
        throws IOException {
        try {
            return WebP.bytes(image, quality, method, threadLevel);
        } catch (LinkageError unavailable) {
            throw new IOException(
                "WebP export is unavailable on this runtime (needs Java 11+ and Kotlin stdlib)",
                unavailable);
        }
    }

    private static void verifySize(BufferedImage read, BufferedImage written, File output) throws IOException {
        if (read == null || read.getWidth() != written.getWidth() || read.getHeight() != written.getHeight()) {
            throw new IOException("Picture verification failed: " + output.getAbsolutePath());
        }
    }

    private static final class WebP {

        static void writeAndVerify(BufferedImage image, File output) throws IOException {
            write(image, output);
            verify(image, output);
        }

        static byte[] bytes(BufferedImage image, float quality, int method, int threadLevel) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
                write(image, stream, quality, method, threadLevel);
            }
            return bytes.toByteArray();
        }

        private static void write(BufferedImage image, File output) throws IOException {
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(output)) {
                write(image, stream, -1.0F, LOSSLESS_METHOD, 0);
            }
        }

        /** @param quality the lossy quality, or a negative number for lossless */
        private static void write(BufferedImage image, ImageOutputStream stream, float quality, int method,
            int threadLevel) throws IOException {
            // The service provider is created directly: the game's class loader does not reliably let ImageIO find
            // plugins on its own.
            ImageWriter writer = new WebPImageWriterSpi().createWriterInstance(null);
            try {
                WebPWriteParam parameters = (WebPWriteParam) writer.getDefaultWriteParam();
                parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                boolean lossless = quality < 0.0F;
                parameters.setCompressionType((lossless ? CompressionType.Lossless : CompressionType.Lossy).name());
                parameters.setCompressionQuality(lossless ? 0.8F : quality);
                parameters.setMethod(method);
                parameters.setThreadLevel(threadLevel);
                // Lossless alone may still rewrite the colour of fully transparent pixels.
                if (lossless) parameters.setExact(true);
                // Keeps the hard colour edges of block textures from smearing in lossy frames.
                else parameters.setUseSharpYUV(true);
                writer.setOutput(stream);
                writer.write(null, new IIOImage(image, null, null), parameters);
            } finally {
                writer.dispose();
            }
        }

        /** A lossy file can only be checked for being a picture of the right size. */
        static void verifyReadable(BufferedImage image, File output) throws IOException {
            ImageReader reader = new WebPImageReaderSpi().createReaderInstance(null);
            try (ImageInputStream stream = ImageIO.createImageInputStream(output)) {
                reader.setInput(stream);
                verifySize(reader.read(0), image, output);
            } finally {
                reader.dispose();
            }
        }

        /** Lossless is a promise about pixels, so it is checked pixel by pixel. */
        private static void verify(BufferedImage image, File output) throws IOException {
            ImageReader reader = new WebPImageReaderSpi().createReaderInstance(null);
            try (ImageInputStream stream = ImageIO.createImageInputStream(output)) {
                reader.setInput(stream);
                BufferedImage read = reader.read(0);
                verifySize(read, image, output);
                int width = image.getWidth();
                int[] expected = new int[width];
                int[] actual = new int[width];
                for (int y = 0; y < image.getHeight(); y++) {
                    image.getRGB(0, y, width, 1, expected, 0, width);
                    read.getRGB(0, y, width, 1, actual, 0, width);
                    if (!Arrays.equals(expected, actual)) {
                        throw new IOException(
                            "WebP verification failed: row " + y + " differs: " + output.getAbsolutePath());
                    }
                }
            } finally {
                reader.dispose();
            }
        }
    }
}
