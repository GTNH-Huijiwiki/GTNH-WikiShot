package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.function.IntSupplier;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.RenderClock;

/**
 * Finds out whether a picture moves and, when it does, samples one loop of it.
 *
 * <p>
 * Two things can move: animated block textures, which Angelica reports as drawn or not, and renderers that follow the
 * clock. Textures are probed at their actual frame boundaries with the clock held still. A loop covers their common
 * period where that is short enough, and every distinct state is rendered once.
 * </p>
 */
final class AnimationRecorder {

    @FunctionalInterface
    interface Clock {

        void show(int tick, List<TextureAtlasSprite> sprites);
    }

    /** Draws the scene as the export frames it, at whatever the clock currently shows. */
    interface Frames {

        BufferedImage render() throws Exception;
    }

    static final class Recording {

        final List<BufferedImage> frames;
        final int frameMillis;
        final String summary;

        private Recording(List<BufferedImage> frames, int frameMillis, String summary) {
            this.frames = frames;
            this.frameMillis = frameMillis;
            this.summary = summary;
        }
    }

    private static final int MILLIS_PER_TICK = 50;
    /** Samples for renderers driven by the world clock, which have no texture metadata. */
    private static final int[] CLOCK_PROBES = { 3, 11, 29 };
    /** A loop for movement that follows the clock, whose own period is unknown or too long to cover. */
    private static final int CLOCK_LOOP_TICKS = 60;
    /** Five seconds: an animation only has to show that the machine moves, so longer periods are cut off. */
    private static final int MAX_LOOP_TICKS = 100;
    /** Shared by the whole atlas and all its subgroups, including clients without per-draw sprite marks. */
    private static final int MAX_TEXTURE_PROBES = 100;
    /** A bounded search that could not decide whether the picture was still. */
    private static final int INCONCLUSIVE = -1;
    /** A loop of up to three seconds keeps all twenty ticks a second; longer ones are thinned to this many frames. */
    static final int MAX_FRAMES = 60;
    /**
     * Pixel budget across all buffered animation frames (~256 MB BufferedImage, ~512 MB peak with encoder int[] copy).
     * Keeps 1024x1024 at the full 60 frames while preventing OOM at 2048+ resolutions.
     */
    private static final long MAX_RECORDING_PIXELS = 64L * 1024L * 1024L;
    /** Movement that follows the clock is drawn every tick, as the game draws it at least that often. */
    private static final int CLOCK_STEP_TICKS = 1;

    private final Clock clock;
    private final IntSupplier preferredLoopTicks;
    private final List<TextureAtlasSprite> all;

    AnimationRecorder(Clock clock, IntSupplier preferredLoopTicks, List<TextureAtlasSprite> all) {
        this.clock = clock;
        this.preferredLoopTicks = preferredLoopTicks;
        this.all = all;
    }

    /**
     * @param still  the picture at tick zero
     * @param drawn  the animated textures that picture used, as far as the client reports them
     * @param frames renders the same picture again
     * @return one loop, or {@code null} when nothing moves
     */
    Recording record(BufferedImage still, List<TextureAtlasSprite> drawn, Frames frames) throws Exception {
        long framePixels = (long) still.getWidth() * (long) still.getHeight();
        int frameBudget = framePixels <= 0L ? MAX_FRAMES
            : (int) Math.min(MAX_FRAMES, MAX_RECORDING_PIXELS / framePixels);
        if (frameBudget < 2) {
            throw new IOException(
                "Recording memory budget cannot hold two " + still.getWidth() + "x" + still.getHeight() + " frames");
        }
        List<TextureAtlasSprite> textures = drawn.isEmpty() ? all : drawn;
        try {
            int[] base = pixels(still);
            clock.show(0, textures);
            int clockChange = clockChange(base, frames);
            clock.show(0, Collections.emptyList());
            TextureVisibility visibility = new TextureVisibility(base, frames);
            int textureChange = visibility.find(textures);
            if (textureChange <= 0 && textures.size() < all.size()) {
                // A renderer can mark a decoration but omit the animated face it drew. Probe the full atlas
                // together, using the same budget, before concluding the picture is still.
                visibility.moving.clear();
                textureChange = visibility.find(all);
            }
            if (clockChange <= 0 && textureChange <= 0) {
                if (clockChange == INCONCLUSIVE || textureChange == INCONCLUSIVE) {
                    throw new IOException("Animation probe budget exhausted before stillness could be confirmed");
                }
                return null;
            }
            boolean clockMoves = clockChange != 0;
            List<TextureAtlasSprite> moving = visibility.moving;

            long common = 1;
            int longest = 1;
            int step = 0;
            for (TextureAtlasSprite sprite : moving) {
                int period = RenderClock.periodTicks(sprite);
                longest = Math.max(longest, period);
                if (common <= MAX_LOOP_TICKS) common = common / RenderClock.gcd((int) common, period) * period;
                step = RenderClock.gcd(step, RenderClock.stepTicks(sprite));
            }
            int loop = common <= MAX_LOOP_TICKS ? (int) common : Math.min(MAX_LOOP_TICKS, longest);
            if (clockMoves) {
                int preferred = preferredLoopTicks.getAsInt();
                if (preferred > 0) loop = Math.max(2, Math.min(MAX_LOOP_TICKS, preferred));
                else {
                    // Whole texture loops, at least as long as the clock's.
                    int whole = loop;
                    while (loop < CLOCK_LOOP_TICKS) loop += whole;
                    loop = Math.min(MAX_LOOP_TICKS, loop);
                }
                step = CLOCK_STEP_TICKS;
            }
            step = Math.max(Math.min(step, loop / 2), (loop + frameBudget - 1) / frameBudget);
            // Thinning can miss a brief change. Keep the observed clock and texture states at their nearest
            // sampled slots; a texture beyond the capture window only advances the texture there.
            int clockSlot = sampleSlot(clockChange, step, loop);
            int textureSlot = sampleSlot(textureChange, step, loop);

            Map<String, BufferedImage> rendered = new LinkedHashMap<>();
            List<BufferedImage> sequence = new ArrayList<>();
            for (int tick = 0; tick < loop; tick += step) {
                int clockTick = tick == clockSlot && clockChange < loop ? clockChange : tick;
                int textureTick = tick == textureSlot ? textureChange : clockTick;
                String state = state(moving, clockMoves ? clockTick : textureTick, clockMoves);
                BufferedImage frame = rendered.get(state);
                if (frame == null) {
                    clock.show(textureTick, moving);
                    if (textureTick != clockTick) clock.show(clockTick, Collections.emptyList());
                    frame = tick == 0 ? still : frames.render();
                    rendered.put(state, frame);
                }
                sequence.add(frame);
            }
            String summary = "loopTicks=" + loop
                + ", stepTicks="
                + step
                + ", frames="
                + sequence.size()
                + ", rendered="
                + rendered.size()
                + ", textures="
                + moving.size()
                + (drawn.isEmpty() ? " (unmarked)" : "")
                + ", clock="
                + clockMoves;
            WikiShot.LOG.debug("Animation sampled: {}", summary);
            return new Recording(sequence, step * MILLIS_PER_TICK, summary);
        } finally {
            clock.show(0, all);
        }
    }

    private int clockChange(int[] base, Frames frames) throws Exception {
        int period = preferredLoopTicks.getAsInt();
        if (period <= 0) {
            for (int probe : CLOCK_PROBES) {
                if (clockChangesAt(probe, base, frames)) return probe;
            }
            // A renderer can first announce its loop while drawing a probe.
            period = preferredLoopTicks.getAsInt();
            if (period <= 0) return 0;
        }
        for (int tick = 1; tick < Math.min(period, MAX_LOOP_TICKS); tick++) {
            if (clockChangesAt(tick, base, frames)) return tick;
        }
        return period <= MAX_LOOP_TICKS ? 0 : INCONCLUSIVE;
    }

    private boolean clockChangesAt(int tick, int[] base, Frames frames) throws Exception {
        clock.show(tick, Collections.emptyList());
        return !Arrays.equals(base, pixels(frames.render()));
    }

    private static int sampleSlot(int change, int step, int loop) {
        if (change <= 0) return -1;
        return Math.min((loop - 1) / step, Math.max(1, change / step)) * step;
    }

    /** Narrows the atlas to textures the picture actually shows, under one shared budget of pixel comparisons. */
    private final class TextureVisibility {

        final List<TextureAtlasSprite> moving = new ArrayList<>();
        final int[] base;
        final Frames frames;
        int remaining = MAX_TEXTURE_PROBES;

        TextureVisibility(int[] base, Frames frames) {
            this.base = base;
            this.frames = frames;
        }

        /** Returns a visible change tick, zero for a still group, or INCONCLUSIVE when untested frames remain. */
        int find(List<TextureAtlasSprite> candidates) throws Exception {
            if (candidates.isEmpty()) return 0;
            NavigableSet<Integer> probes = new TreeSet<>();
            boolean complete = true;
            for (TextureAtlasSprite sprite : candidates) {
                if (!RenderClock.addFrameChangeTicks(sprite, probes, remaining)) complete = false;
            }
            int change = complete ? 0 : INCONCLUSIVE;
            for (int tick : probes) {
                remaining--;
                clock.show(tick, candidates);
                clock.show(0, Collections.emptyList());
                if (!Arrays.equals(base, pixels(frames.render()))) {
                    change = tick;
                    break;
                }
            }
            clock.show(0, candidates);
            if (change == 0) return 0;
            int before = moving.size();
            if (change > 0 && candidates.size() > 1) {
                int half = candidates.size() / 2;
                find(candidates.subList(0, half));
                find(candidates.subList(half, candidates.size()));
            }
            // Keep unresolved groups and groups that only change the picture together in an active recording.
            if (moving.size() == before) moving.addAll(candidates);
            return change;
        }
    }

    /** What a tick looks like: the stored image of each moving texture, plus the tick itself if the clock matters. */
    private static String state(List<TextureAtlasSprite> textures, int tick, boolean clockMoves) {
        if (clockMoves) return Integer.toString(tick);
        StringBuilder state = new StringBuilder();
        for (TextureAtlasSprite sprite : textures) {
            state.append(RenderClock.frameAt(sprite, tick))
                .append(',');
        }
        return state.toString();
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }
}
