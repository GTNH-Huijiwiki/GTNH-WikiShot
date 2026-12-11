package dev.wikishot.client.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Date;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;

class SceneCoverTest {

    private static final String STEM = "structure_example.v2";
    private static final String MODULE = "other_multiblock";
    private static final byte[] OLD_PICTURE = { 1, 2, 3 };

    @TempDir
    Path directory;

    @Test
    void freshSceneReplacesAnExistingPictureAtItsExactWebpName() throws IOException {
        Path scene = directory.resolve(STEM + ".json");
        Path existing = Files.write(directory.resolve(STEM + ".webp"), OLD_PICTURE);
        BufferedImage cover = new BufferedImage(16, 20, BufferedImage.TYPE_INT_ARGB);
        cover.setRGB(0, 0, 0xFF804020);

        File written = ImageFileWriter.writeSceneCover(cover, scene.toFile(), true);

        assertEquals(existing.toFile(), written);
        BufferedImage read = ImageIO.read(written);
        assertNotNull(read);
        assertEquals(cover.getWidth(), read.getWidth());
        assertEquals(cover.getHeight(), read.getHeight());
    }

    @Test
    void unavailableWebpUsesTheViewerPngNameIncludingTheSceneNumber() throws IOException {
        Path scene = directory.resolve(STEM + "-2.json");
        Files.createFile(
            Files.createDirectory(directory.resolve(STEM + "-2.webp"))
                .resolve("occupied"));
        BufferedImage cover = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);

        File fallback = ImageFileWriter.writeSceneCover(cover, scene.toFile(), false);

        assertEquals(
            directory.resolve("Structures-" + STEM + "-2.cover.png")
                .toFile(),
            fallback);
        assertEquals(
            cover.getWidth(),
            ImageIO.read(fallback)
                .getWidth());
    }

    @Test
    void failedReplacementKeepsThePreviousCover() throws IOException {
        File scene = directory.resolve(STEM + ".json")
            .toFile();
        Path existing = Files.write(directory.resolve(STEM + ".webp"), OLD_PICTURE);

        assertThrows(IOException.class, () -> ExportPathResolver.writeCompanion(scene, "", ".webp", file -> {
            Files.write(file.toPath(), new byte[] { 9 });
            throw new IOException("interrupted write");
        }));

        assertArrayEquals(OLD_PICTURE, Files.readAllBytes(existing));
    }

    @Test
    void existingCacheReplacesOnlyTheCoverMatchingTheAllocatedSceneNumber() throws IOException {
        Date day = new Date(1700000000000L);
        Path first = ExportPathResolver.allocate(directory.toFile(), MODULE, STEM, "json", day)
            .toPath();
        byte[] oldJson = { 0 };
        Files.write(first, oldJson);
        Path firstCover = Files.write(first.resolveSibling(STEM + ".webp"), OLD_PICTURE);
        Path secondCover = Files.write(first.resolveSibling(STEM + "-2.webp"), OLD_PICTURE);

        Path entry = Files.createDirectories(directory.resolve("wikishot/cache/ab/abcd"));
        Files.write(entry.resolve("stem.txt"), STEM.getBytes(StandardCharsets.UTF_8));
        byte[] sceneBytes = "{}".getBytes(StandardCharsets.UTF_8);
        byte[] coverBytes = { 5, 6, 7 };
        Files.write(entry.resolve("@.json"), sceneBytes);
        Files.write(entry.resolve("@.webp"), coverBytes);
        ExportFiles restored = new RenderCache(directory.toFile())
            .restore("abcd", request(ExportFormat.LIGHTNING_SCENE), day);

        assertNotNull(restored);
        assertEquals(
            first.resolveSibling(STEM + "-2.json")
                .toFile(),
            restored.main);
        assertEquals(Collections.singletonList(secondCover.toFile()), restored.companions);
        assertArrayEquals(oldJson, Files.readAllBytes(first));
        assertArrayEquals(OLD_PICTURE, Files.readAllBytes(firstCover));
        assertArrayEquals(sceneBytes, Files.readAllBytes(restored.main.toPath()));
        assertArrayEquals(coverBytes, Files.readAllBytes(secondCover));
    }

    @Test
    void cacheStoresTheUnnumberedStemAndReturnsTheAnimationFromThisExport() throws IOException {
        Path main = Files.write(directory.resolve(STEM + "-3.webp"), OLD_PICTURE);
        byte[] animationBytes = { 8, 1 };
        Path animation = Files.write(directory.resolve(STEM + "-3_dynamic.webp"), animationBytes);
        RenderCache cache = new RenderCache(directory.toFile());
        cache.store("1122", ExportFiles.written(STEM, main.toFile(), animation.toFile()));

        ExportFiles restored = cache.restore("1122", request(ExportFormat.WEBP), new Date(1700000000000L));

        assertNotNull(restored);
        assertEquals(STEM + ".webp", restored.main.getName());
        File restoredAnimation = new File(restored.main.getParentFile(), STEM + "_dynamic.webp");
        assertEquals(Collections.singletonList(restoredAnimation), restored.companions);
        assertArrayEquals(animationBytes, Files.readAllBytes(restoredAnimation.toPath()));
    }

    @Test
    void sceneWithTwoFailedCoversReleasesItsNumberForRetry() throws Exception {
        Date day = new Date(1700000000000L);
        Path first = ExportPathResolver.allocate(directory.toFile(), MODULE, STEM, "json", day)
            .toPath();
        byte[] oldJson = { 7 };
        Files.write(first, oldJson);
        Path firstCover = Files.write(first.resolveSibling(STEM + ".webp"), OLD_PICTURE);
        Path second = first.resolveSibling(STEM + "-2.json");
        Path secondCover = Files.createDirectory(first.resolveSibling(STEM + "-2.webp"));
        Path blocker = Files.createFile(secondCover.resolve("occupied"));
        Path png = Files.createDirectory(first.resolveSibling("Structures-" + STEM + "-2.cover.png"));
        Files.createFile(png.resolve("occupied"));
        BufferedImage cover = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        ExportRequest request = request(ExportFormat.LIGHTNING_SCENE);
        ExportService.SceneWriter json = out -> out.write("{}");

        assertThrows(
            IOException.class,
            () -> ExportService.writeSceneFiles(directory.toFile(), request, STEM, day, cover, json));
        assertFalse(Files.exists(second));
        assertArrayEquals(oldJson, Files.readAllBytes(first));
        assertArrayEquals(OLD_PICTURE, Files.readAllBytes(firstCover));

        Files.delete(blocker);
        Files.delete(secondCover);
        Files.write(secondCover, OLD_PICTURE);
        ExportFiles retry = ExportService.writeSceneFiles(directory.toFile(), request, STEM, day, cover, json);

        assertEquals(second.toFile(), retry.main);
        assertEquals(Collections.singletonList(secondCover.toFile()), retry.companions);
        assertEquals(
            cover.getWidth(),
            ImageIO.read(secondCover.toFile())
                .getWidth());
        assertArrayEquals(oldJson, Files.readAllBytes(first));
        assertArrayEquals(OLD_PICTURE, Files.readAllBytes(firstCover));
    }

    @Test
    void interruptedCacheCopyReleasesThePrimaryAndPreservesTheExistingCover() throws IOException {
        Date day = new Date(1700000000000L);
        Path main = ExportPathResolver.allocate(directory.toFile(), MODULE, STEM, "json", day)
            .toPath();
        Path cover = Files.write(main.resolveSibling(STEM + ".webp"), OLD_PICTURE);
        RenderCache cache = new RenderCache(directory.toFile());
        ExportRequest request = request(ExportFormat.LIGHTNING_SCENE);
        InputStream broken = new InputStream() {

            private int remaining = 2;

            @Override
            public int read() throws IOException {
                if (remaining-- > 0) return 42;
                throw new IOException("Cached source interrupted");
            }
        };

        assertThrows(IOException.class, () -> cache.restoreFiles(request, day, STEM, broken, new File[0]));
        assertFalse(Files.exists(main));
        assertArrayEquals(OLD_PICTURE, Files.readAllBytes(cover));

        Path source = Files.createDirectory(directory.resolve("source"));
        File cachedScene = Files.write(source.resolve(STEM + ".json"), "{}".getBytes(StandardCharsets.UTF_8))
            .toFile();
        byte[] newCover = { 8, 9 };
        File cachedCover = Files.write(source.resolve(STEM + ".webp"), newCover)
            .toFile();
        cache.store("aabb", ExportFiles.written(STEM, cachedScene, cachedCover));
        ExportFiles retry = cache.restore("aabb", request, day);

        assertNotNull(retry);
        assertEquals(main.toFile(), retry.main);
        assertArrayEquals(newCover, Files.readAllBytes(cover));
    }

    @Test
    void overlappingPictureReservationsClaimDistinctNamesBeforeWriting() throws IOException {
        Date day = new Date(1700000000000L);
        try (ExportPathResolver.ReservedMain first = ExportPathResolver
            .reserve(directory.toFile(), MODULE, STEM, "png", day)) {
            Path secondName;
            try (ExportPathResolver.ReservedMain second = ExportPathResolver
                .reserve(directory.toFile(), MODULE, STEM, "png", day)) {
                secondName = second.file.toPath();
                assertEquals(STEM + "-2.png", second.file.getName());
                Files.write(secondName, new byte[] { 1 });
            }
            assertFalse(Files.exists(secondName));
            Files.write(first.file.toPath(), OLD_PICTURE);
            first.commit();
        }
        File next = ExportPathResolver.allocate(directory.toFile(), MODULE, STEM, "png", day);
        assertEquals(STEM + "-2.png", next.getName());
        assertArrayEquals(
            OLD_PICTURE,
            Files.readAllBytes(
                next.toPath()
                    .resolveSibling(STEM + ".png")));
    }

    private static ExportRequest request(ExportFormat format) {
        return new ExportRequest(
            MODULE,
            "example",
            CameraInteractionState.orthographic(0, 0),
            new OutputSettings(16, 16, BackgroundSettings.transparent()),
            Collections.emptyMap(),
            format);
    }
}
