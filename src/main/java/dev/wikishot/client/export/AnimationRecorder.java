package dev.wikishot.client.export;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import dev.wikishot.WikiShot;
import dev.wikishot.client.render.RenderClock;

/**
 * Finds out whether a picture moves and, when it does, samples one loop of it.
 *
 * <p>
 * Two things can move: animated block textures, which Angelica reports as drawn or not, and renderers that follow the
 * clock. A few probe ticks tell whether either changes any pixel, so a still machine costs only those probes. A loop
 * covers the textures' common period where that is short enough, and every distinct state is rendered once.
 * </p>
 */
final class AnimationRecorder {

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
    /** Ticks no short texture period divides, so a moving picture is unlikely to look still at all of them. */
    private static final int[] PROBES = { 3, 11, 29 };
    /** A loop for movement that follows the clock, whose own period is unknown or too long to cover. */
    private static final int CLOCK_LOOP_TICKS = 60;
    /** Five seconds: an animation only has to show that the machine moves, so longer periods are cut off. */
    private static final int MAX_LOOP_TICKS = 100;
    /** A loop of up to three seconds keeps all twenty ticks a second; longer ones are thinned to this many frames. */
    static final int MAX_FRAMES = 60;
    /**
     * Pixel budget across all buffered animation frames (~256 MB BufferedImage, ~512 MB peak with encoder int[] copy).
     * Keeps 1024x1024 at the full 60 frames while preventing OOM at 2048+ resolutions.
     */
    private static final long MAX_RECORDING_PIXELS = 64L * 1024L * 1024L;
    /** Movement that follows the clock is drawn every tick, as the game draws it at least that often. */
    private static final int CLOCK_STEP_TICKS = 1;

    private AnimationRecorder() {}

    /**
     * @param clock  held at tick zero
     * @param still  the picture at tick zero
     * @param drawn  the animated textures that picture used, as far as the client reports them
     * @param frames renders the same picture again
     * @return one loop, or {@code null} when nothing moves
     */
    static Recording record(RenderClock clock, BufferedImage still, List<TextureAtlasSprite> drawn, Frames frames)
        throws Exception {
        long framePixels = (long) still.getWidth() * (long) still.getHeight();
        int frameBudget = framePixels <= 0L ? MAX_FRAMES
            : (int) Math.min(MAX_FRAMES, MAX_RECORDING_PIXELS / framePixels);
        if (frameBudget < 2) {
            WikiShot.LOG.warn(
                "Animation skipped: output {}x{} exceeds recording memory budget ({} px max)",
                still.getWidth(),
                still.getHeight(),
                MAX_RECORDING_PIXELS);
            return null;
        }
        List<TextureAtlasSprite> all = RenderClock.allAnimatedSprites();
        List<TextureAtlasSprite> textures = drawn.isEmpty() ? all : drawn;
        try {
            int[] base = pixels(still);
            boolean textureMoves = false;
            boolean clockMoves = false;
            for (int probe : PROBES) {
                // The clock alone first, with the textures left at tick zero.
                clock.show(0, textures);
                clock.show(probe, Collections.<TextureAtlasSprite>emptyList());
                int[] clockOnly = pixels(frames.render());
                clockMoves |= !Arrays.equals(base, clockOnly);
                clock.show(probe, textures);
                textureMoves |= !Arrays.equals(clockOnly, pixels(frames.render()));
                if (clockMoves && textureMoves) break;
            }
            List<TextureAtlasSprite> moving = textureMoves ? visible(clock, base, textures, frames)
                : Collections.<TextureAtlasSprite>emptyList();
            if (!clockMoves && moving.isEmpty()) return null;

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
                // Whole texture loops, at least as long as the clock's.
                int whole = loop;
                while (loop < CLOCK_LOOP_TICKS) loop += whole;
                loop = Math.min(MAX_LOOP_TICKS, loop);
                step = step == 0 ? CLOCK_STEP_TICKS : RenderClock.gcd(step, CLOCK_STEP_TICKS);
                step = Math.max(CLOCK_STEP_TICKS, step);
            }
            if (clockMoves && clock.preferredLoopTicks() > 0) {
                loop = clock.preferredLoopTicks();
                step = CLOCK_STEP_TICKS;
            }
            step = Math.max(Math.max(1, step), (loop + frameBudget - 1) / frameBudget);

            Map<String, BufferedImage> rendered = new LinkedHashMap<>();
            List<BufferedImage> sequence = new ArrayList<>();
            for (int tick = 0; tick < loop; tick += step) {
                String state = state(moving, tick, clockMoves);
                BufferedImage frame = rendered.get(state);
                if (frame == null) {
                    clock.show(tick, moving);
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

    /**
     * The textures among the candidates whose frames change the picture, found by halving. The client also marks
     * textures the picture never shows, not the same ones every time, and one of those with a long period would
     * stretch the loop.
     *
     * <p>
     * Expects the clock at tick zero and leaves it there.
     * </p>
     */
    private static List<TextureAtlasSprite> visible(RenderClock clock, int[] base, List<TextureAtlasSprite> candidates,
        Frames frames) throws Exception {
        int longest = 1;
        for (TextureAtlasSprite sprite : candidates) longest = Math.max(longest, RenderClock.periodTicks(sprite));
        boolean changes = false;
        // Half a period reaches a texture that holds its first frame past every fixed probe.
        for (int index = 0; !changes && index <= PROBES.length; index++) {
            // These textures move on while the clock stays at zero.
            clock.show(index < PROBES.length ? PROBES[index] : longest / 2, candidates);
            clock.show(0, Collections.<TextureAtlasSprite>emptyList());
            changes = !Arrays.equals(base, pixels(frames.render()));
        }
        clock.show(0, candidates);
        if (!changes) return Collections.emptyList();
        if (candidates.size() == 1) return candidates;
        int half = candidates.size() / 2;
        List<TextureAtlasSprite> found = new ArrayList<>(visible(clock, base, candidates.subList(0, half), frames));
        found.addAll(visible(clock, base, candidates.subList(half, candidates.size()), frames));
        return found;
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
