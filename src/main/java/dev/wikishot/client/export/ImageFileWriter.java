package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import com.luciad.imageio.webp.CompressionType;
import com.luciad.imageio.webp.WebPImageReaderSpi;
import com.luciad.imageio.webp.WebPImageWriterSpi;
import com.luciad.imageio.webp.WebPWriteParam;

import dev.wikishot.client.gui.contract.ExportFormat;

/** Writes one rendered picture and reads it back before calling it written. */
final class ImageFileWriter {

    private static final int WEBP_METHOD = 4;

    private ImageFileWriter() {}

    static void writeAndVerify(BufferedImage image, ExportFormat format, File output) throws IOException {
        if (format == ExportFormat.WEBP) {
            // Nothing touches the WebP library unless WebP is asked for: it targets Java 11, and a Java 8 game
            // must still be able to export PNG.
            try {
                WebP.writeAndVerify(image, output);
            } catch (UnsupportedClassVersionError tooOld) {
                throw new IOException("WebP export needs a Java 11 or newer game; export PNG instead", tooOld);
            }
            return;
        }
        if (format != ExportFormat.PNG) throw new IllegalArgumentException("Not a picture format: " + format);
        if (!ImageIO.write(image, "png", output)) throw new IOException("No PNG writer is available");
        verifySize(ImageIO.read(output), image, output);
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

        private static void write(BufferedImage image, File output) throws IOException {
            // The service provider is created directly: the game's class loader does not reliably let ImageIO find
            // plugins on its own.
            ImageWriter writer = new WebPImageWriterSpi().createWriterInstance(null);
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(output)) {
                WebPWriteParam parameters = (WebPWriteParam) writer.getDefaultWriteParam();
                parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                parameters.setCompressionType(CompressionType.Lossless.name());
                parameters.setCompressionQuality(0.8F);
                parameters.setMethod(WEBP_METHOD);
                parameters.setThreadLevel(0);
                // Lossless alone may still rewrite the colour of fully transparent pixels.
                parameters.setExact(true);
                writer.setOutput(stream);
                writer.write(null, new IIOImage(image, null, null), parameters);
            } finally {
                writer.dispose();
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
