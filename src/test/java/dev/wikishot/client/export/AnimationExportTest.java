package dev.wikishot.client.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationFrame;
import net.minecraft.client.resources.data.AnimationMetadataSection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.render.RenderClock;

class AnimationExportTest {

    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    @TempDir
    Path directory;

    @Test
    void findsTheSingleChangedTickAfterAFortyTickHoldAmongUnmarkedTextures() throws Exception {
        TextureAtlasSprite visible = sprite(40, RED, BLUE);
        Scene scene = new Scene(visible);
        List<TextureAtlasSprite> atlas = Arrays.asList(sprite(1, RED, BLUE), visible);

        AnimationRecorder.Recording recording = scene.record(atlas);

        assertNotNull(recording);
        assertEquals(41, recording.frames.size());
        assertEquals(50, recording.frameMillis);
        assertEquals(
            RED,
            recording.frames.get(39)
                .getRGB(0, 0));
        assertEquals(
            BLUE,
            recording.frames.get(40)
                .getRGB(0, 0));
        assertEquals(0, scene.tick);
        assertEquals(
            RED,
            scene.picture()
                .getRGB(0, 0));
    }

    @Test
    void markingOnlyAnUnrelatedDecorationStillFindsTheVisibleTexture() throws Exception {
        TextureAtlasSprite decoration = sprite(1, RED, BLUE);
        TextureAtlasSprite visible = sprite(40, RED, BLUE);
        Scene scene = new Scene(visible);
        AnimationRecorder recorder = new AnimationRecorder(scene, () -> 0, Arrays.asList(decoration, visible));

        AnimationRecorder.Recording recording = recorder
            .record(scene.picture(), Collections.singletonList(decoration), scene::picture);

        assertNotNull(recording);
        assertEquals(
            RED,
            recording.frames.get(39)
                .getRGB(0, 0));
        assertEquals(
            BLUE,
            recording.frames.get(40)
                .getRGB(0, 0));
        assertEquals(0, scene.tick);
        assertEquals(
            RED,
            scene.picture()
                .getRGB(0, 0));
    }

    @Test
    void anAlreadyVisibleMarkedTextureDoesNotProbeTheRestOfTheAtlas() throws Exception {
        TextureAtlasSprite decoration = sprite(1, RED, BLUE);
        TextureAtlasSprite visible = sprite(40, RED, BLUE);
        Scene scene = new Scene(visible);
        AtomicInteger decorationProbes = new AtomicInteger();
        AnimationRecorder.Clock clock = (tick, sprites) -> {
            if (tick > 0 && sprites.contains(decoration)) decorationProbes.incrementAndGet();
            scene.show(tick, sprites);
        };
        AnimationRecorder recorder = new AnimationRecorder(clock, () -> 0, Arrays.asList(decoration, visible));

        AnimationRecorder.Recording recording = recorder
            .record(scene.picture(), Collections.singletonList(visible), scene::picture);

        assertNotNull(recording);
        assertEquals(
            BLUE,
            recording.frames.get(40)
                .getRGB(0, 0));
        assertEquals(0, decorationProbes.get());
    }

    @Test
    void holdsBeyondTheCaptureWindowStillShowTheChangeWithinTheFrameBudget() throws Exception {
        TextureAtlasSprite visible = sprite(Integer.MAX_VALUE, RED, BLUE);
        Scene scene = new Scene(visible);

        AnimationRecorder.Recording recording = scene.record(Collections.singletonList(visible));

        assertNotNull(recording);
        assertTrue(recording.frames.size() <= AnimationRecorder.MAX_FRAMES);
        assertEquals(
            RED,
            recording.frames.get(0)
                .getRGB(0, 0));
        assertEquals(
            BLUE,
            recording.frames.get(recording.frames.size() - 1)
                .getRGB(0, 0));
        assertTrue(scene.draws < 10);
    }

    @Test
    void repeatedEntriesCanHoldAFramePastTheWindowWithoutMovingTheWorldClock() throws Exception {
        TextureAtlasSprite visible = sprite(
            RED,
            BLUE,
            Arrays.asList(new AnimationFrame(0, 100), new AnimationFrame(0, 40), new AnimationFrame(1, 1)));
        Scene scene = new Scene(visible, true);
        AnimationRecorder recorder = new AnimationRecorder(scene, () -> 12, Collections.singletonList(visible));

        AnimationRecorder.Recording recording = recorder
            .record(scene.picture(), Collections.emptyList(), scene::picture);

        assertNotNull(recording);
        assertEquals(12, recording.frames.size());
        for (int tick = 0; tick < 12; tick++) {
            BufferedImage sampled = recording.frames.get(tick);
            assertEquals(tick == 11 ? BLUE : RED, sampled.getRGB(0, 0));
            assertEquals(0xFF000000 | tick, sampled.getRGB(1, 0));
        }
    }

    @Test
    void differentFrameIndicesCanHaveIdenticalPixelsBeforeALateVisibleChange() throws Exception {
        TextureAtlasSprite visible = sprite(
            new int[] { RED, RED, BLUE },
            Arrays.asList(new AnimationFrame(0, 100), new AnimationFrame(1, 40), new AnimationFrame(2, 1)));
        Scene scene = new Scene(visible);

        AnimationRecorder.Recording recording = scene.record(Collections.singletonList(visible));

        assertNotNull(recording);
        assertEquals(
            RED,
            recording.frames.get(0)
                .getRGB(0, 0));
        assertEquals(
            BLUE,
            recording.frames.get(recording.frames.size() - 1)
                .getRGB(0, 0));
        assertTrue(scene.draws < 10);
        assertEquals(
            RED,
            scene.picture()
                .getRGB(0, 0));
    }

    @Test
    void clockDrivenRendererKeepsItsOwnPeriodWithNoAnimatedTexture() throws Exception {
        Scene scene = new Scene(null);
        AnimationRecorder recorder = new AnimationRecorder(scene, () -> 12, Collections.emptyList());
        AnimationRecorder.Recording recording = recorder
            .record(scene.picture(), Collections.emptyList(), scene::picture);

        assertNotNull(recording);
        assertEquals(12, recording.frames.size());
        assertEquals(50, recording.frameMillis);
        assertEquals(
            BLUE,
            recording.frames.get(1)
                .getRGB(0, 0));
        assertEquals(0, scene.tick);
    }

    @Test
    void aKnownClockPeriodKeepsTheOnlyVisibleTick() throws Exception {
        AtomicInteger worldTick = new AtomicInteger();
        AnimationRecorder recorder = new AnimationRecorder(
            (tick, sprites) -> worldTick.set(tick),
            () -> 60,
            Collections.emptyList());
        AnimationRecorder.Frames draw = () -> {
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, worldTick.get() == 40 ? BLUE : RED);
            return image;
        };

        AnimationRecorder.Recording recording = recorder.record(draw.render(), Collections.emptyList(), draw);

        assertNotNull(recording);
        assertEquals(60, recording.frames.size());
        for (int tick = 0; tick < 60; tick++) {
            assertEquals(
                tick == 40 ? BLUE : RED,
                recording.frames.get(tick)
                    .getRGB(0, 0));
        }
        assertEquals(0, worldTick.get());
    }

    @Test
    void anUnexaminedPartOfAKnownClockPeriodCannotEstablishStillness() {
        AtomicInteger worldTick = new AtomicInteger();
        AtomicInteger renders = new AtomicInteger();
        AnimationRecorder recorder = new AnimationRecorder(
            (tick, sprites) -> worldTick.set(tick),
            () -> 1000,
            Collections.emptyList());
        AnimationRecorder.Frames draw = () -> {
            renders.incrementAndGet();
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, worldTick.get() == 800 ? BLUE : RED);
            return image;
        };

        assertThrows(IOException.class, () -> recorder.record(draw.render(), Collections.emptyList(), draw));

        assertTrue(renders.get() <= 100);
        assertEquals(0, worldTick.get());
    }

    @Test
    void findingTheVisibleTexturesSharesOneRenderBudgetAcrossTheAtlas() throws Exception {
        List<TextureAtlasSprite> atlas = new ArrayList<>();
        for (int i = 0; i < 128; i++) atlas.add(sprite(1, RED, BLUE));
        Set<TextureAtlasSprite> blue = new HashSet<>();
        AnimationRecorder.Clock clock = (tick, uploaded) -> {
            for (TextureAtlasSprite sprite : uploaded) {
                if (RenderClock.frameAt(sprite, tick) == 1) blue.add(sprite);
                else blue.remove(sprite);
            }
        };
        AtomicInteger renders = new AtomicInteger();
        AnimationRecorder.Frames draw = () -> {
            renders.incrementAndGet();
            BufferedImage pixel = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            pixel.setRGB(0, 0, blue.isEmpty() ? RED : BLUE);
            return pixel;
        };
        AnimationRecorder recorder = new AnimationRecorder(clock, () -> 0, atlas);

        AnimationRecorder.Recording recording = recorder.record(draw.render(), Collections.emptyList(), draw);

        assertNotNull(recording);
        assertEquals(
            BLUE,
            recording.frames.get(1)
                .getRGB(0, 0));
        assertTrue(renders.get() <= 105);
    }

    @Test
    void machineWhoseTextureFramesLookIdenticalIsReusedWithoutAnAttachment() throws Exception {
        TextureAtlasSprite visible = sprite(40, RED, RED);
        Scene scene = new Scene(visible);
        File main = writeStill(scene, "machine.webp");
        ExportFiles files = ExportService
            .writeAnimation("machine", main, "machine", () -> scene.record(Collections.singletonList(visible)));
        RenderCache cache = new RenderCache(directory.toFile());
        cache.store("abcd", files);

        ExportFiles hit = cache.restore("abcd", request(), new Date());

        assertNotNull(hit);
        assertTrue(hit.companions.isEmpty());
        assertArrayEquals(Files.readAllBytes(main.toPath()), Files.readAllBytes(hit.main.toPath()));
    }

    @Test
    void untestedFrameStatesLeaveTheStillUsableWithoutSeedingTheCache() throws IOException {
        int[] colors = new int[102];
        Arrays.fill(colors, RED);
        colors[101] = BLUE;
        List<AnimationFrame> steps = new ArrayList<>();
        for (int i = 0; i < colors.length; i++) steps.add(new AnimationFrame(i, 1));
        TextureAtlasSprite visible = sprite(colors, steps);
        Scene scene = new Scene(visible);
        File main = writeStill(scene, "machine.webp");
        byte[] still = Files.readAllBytes(main.toPath());
        RenderCache cache = new RenderCache(directory.toFile());

        ExportFiles files = ExportService
            .writeAnimation("machine", main, "machine", () -> scene.record(Collections.singletonList(visible)));
        cache.store("abcd", files);

        assertNull(cache.restore("abcd", request(), new Date()));
        assertArrayEquals(still, Files.readAllBytes(files.main.toPath()));
        assertTrue(files.companions.isEmpty());
        assertTrue(scene.draws <= 105);
        assertEquals(0, scene.tick);
    }

    @Test
    void failedAnimationPublishKeepsTheStillAndLetsTheNextExportFillTheCache() throws Exception {
        TextureAtlasSprite visible = sprite(40, RED, BLUE);
        Scene scene = new Scene(visible);
        File main = writeStill(scene, "machine.webp");
        byte[] expectedStill = Files.readAllBytes(main.toPath());
        Path blocked = Files.createDirectory(directory.resolve("machine_dynamic.webp"));
        Files.createFile(blocked.resolve("occupied"));
        RenderCache cache = new RenderCache(directory.toFile());

        ExportFiles first = ExportService
            .writeAnimation("machine", main, "machine", () -> scene.record(Collections.singletonList(visible)));
        ExportResult delivered = ExportResult.pictureSuccess(first, 0L);
        assertTrue(delivered.success);
        assertArrayEquals(expectedStill, Files.readAllBytes(delivered.output.toPath()));
        assertTrue(first.companions.isEmpty());
        cache.store("abcd", first);
        assertNull(cache.restore("abcd", request(), new Date()));

        File retry = writeStill(scene, "machine-2.webp");
        ExportFiles complete = ExportService
            .writeAnimation("machine", retry, "machine", () -> scene.record(Collections.singletonList(visible)));
        cache.store("abcd", complete);
        ExportFiles hit = cache.restore("abcd", request(), new Date());

        assertNotNull(hit);
        assertEquals(1, hit.companions.size());
        byte[] encoded = Files.readAllBytes(directory.resolve("machine-2_dynamic.webp"));
        assertTrue(new String(encoded, StandardCharsets.ISO_8859_1).contains("ANMF"));
        assertArrayEquals(
            encoded,
            Files.readAllBytes(
                hit.companions.get(0)
                    .toPath()));
    }

    @Test
    void tooLittleRecordingMemoryDoesNotClassifyThePictureAsStatic() {
        BufferedImage large = new BufferedImage(8192, 8192, BufferedImage.TYPE_BYTE_BINARY);
        Scene scene = new Scene(null);
        AnimationRecorder recorder = new AnimationRecorder(scene, () -> 0, Collections.emptyList());
        assertThrows(IOException.class, () -> recorder.record(large, Collections.emptyList(), scene::picture));
        assertEquals(0, scene.draws);
    }

    private File writeStill(Scene scene, String name) throws IOException {
        File main = directory.resolve(name)
            .toFile();
        ImageFileWriter.writeAndVerify(scene.picture(), ExportFormat.WEBP, main);
        return main;
    }

    private static ExportRequest request() {
        return new ExportRequest(
            "machines",
            "machine",
            CameraInteractionState.orthographic(0, 0),
            new OutputSettings(16, 16, BackgroundSettings.transparent()),
            Collections.emptyMap(),
            ExportFormat.WEBP);
    }

    private static TextureAtlasSprite sprite(int firstTicks, int firstPixel, int secondPixel) {
        return sprite(
            firstPixel,
            secondPixel,
            Arrays.asList(new AnimationFrame(0, firstTicks), new AnimationFrame(1, 1)));
    }

    private static TextureAtlasSprite sprite(int firstPixel, int secondPixel, List<AnimationFrame> steps) {
        return sprite(new int[] { firstPixel, secondPixel }, steps);
    }

    private static TextureAtlasSprite sprite(int[] pixels, List<AnimationFrame> steps) {
        TextureAtlasSprite sprite = new TextureAtlasSprite("test") {};
        BufferedImage strip = new BufferedImage(1, pixels.length, BufferedImage.TYPE_INT_ARGB);
        strip.setRGB(0, 0, 1, pixels.length, pixels, 0, 1);
        AnimationMetadataSection metadata = new AnimationMetadataSection(steps, 1, 1, 1);
        sprite.loadSprite(new BufferedImage[] { strip }, metadata, false);
        return sprite;
    }

    /** A single drawn pixel. Uploading another sprite or advancing only the world clock leaves its texture alone. */
    private static final class Scene implements AnimationRecorder.Clock {

        final TextureAtlasSprite visible;
        final boolean showClockPixel;
        int tick;
        int frame;
        int draws;

        Scene(TextureAtlasSprite visible) {
            this(visible, false);
        }

        Scene(TextureAtlasSprite visible, boolean showClockPixel) {
            this.visible = visible;
            this.showClockPixel = showClockPixel;
        }

        @Override
        public void show(int newTick, List<TextureAtlasSprite> uploaded) {
            tick = newTick;
            if (visible != null && uploaded.contains(visible)) frame = RenderClock.frameAt(visible, newTick);
        }

        BufferedImage picture() {
            draws++;
            BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            int color = visible == null ? (tick == 0 ? RED : BLUE) : visible.getFrameTextureData(frame)[0][0];
            image.setRGB(0, 0, color);
            if (showClockPixel) image.setRGB(1, 0, 0xFF000000 | tick);
            return image;
        }

        AnimationRecorder.Recording record(List<TextureAtlasSprite> atlas) throws Exception {
            return new AnimationRecorder(this, () -> 0, atlas)
                .record(picture(), Collections.emptyList(), this::picture);
        }
    }
}
