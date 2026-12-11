package dev.wikishot.client.render;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Random;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.util.Timer;
import net.minecraft.world.storage.WorldInfo;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.ReflectionHelper;
import dev.wikishot.WikiShot;

/**
 * Pins everything an export's picture could read from the passing of time, and moves it only when asked, so that the
 * same export draws the same pixels every time and an animation can be sampled tick by tick.
 *
 * <p>
 * Held while a picture is rendered: the animated block textures show the frame of the clock's tick, GregTech's and a
 * few other mods' animation counters, the client world's time and the interpolation fraction are fixed, and the
 * generator behind {@code Math.random()} restarts. Renderers that keep their own time are handled where their
 * TileEntities are prepared. The approach follows GTNH-Dumper's icon render clock.
 * </p>
 *
 * <p>
 * Only the client thread uses it, for the duration of one export.
 * </p>
 */
public final class RenderClock implements AutoCloseable {

    /** The world time and animation counter of tick zero. */
    private static final long BASE_TICK = 6000L;
    private static final String SPRITE_MARKS = "com.gtnewhorizons.angelica.mixins.interfaces.IPatchedTextureAtlasSprite";
    /** Mod animation counters renderers read: class, field, whether it counts ticks (otherwise it stays zero). */
    private static final Object[][] COUNTERS = { { "gregtech.common.GTClient", "mAnimationTick", Boolean.TRUE },
        { "gregtech.common.GTClient", "renderTickTime", Boolean.FALSE },
        { "codechicken.core.internal.CCCEventHandler", "renderTime", Boolean.TRUE },
        { "codechicken.core.internal.CCCEventHandler", "renderFrame", Boolean.FALSE } };

    private static RenderClock active;

    private final List<Object[]> savedCounters = new ArrayList<>();
    private boolean worldSaved;
    private long savedWorldTime;
    private long savedTotalWorldTime;
    private float savedPartialTicks;
    private int tick;
    private int preferredLoopTicks;
    private boolean closed;

    private RenderClock() {}

    /** Whether an export holds the clock right now. */
    public static boolean isHeld() {
        return active != null;
    }

    /** The tick being drawn, counted from the first frame. */
    public static int tick() {
        return active == null ? 0 : active.tick;
    }

    /**
     * Lets a movement with a period of its own say how long one loop of it is. Does nothing unless an export holds
     * the clock.
     */
    public static void preferLoop(int ticks) {
        if (active != null) active.preferredLoopTicks = ticks;
    }

    /** The loop asked for during this hold, or zero. */
    public int preferredLoopTicks() {
        return preferredLoopTicks;
    }

    /** The total world time of the tick being drawn. */
    public static long worldTime() {
        return BASE_TICK + tick();
    }

    /**
     * Takes the clock at tick zero. Nested holds are refused: one export owns the clock from start to finish.
     *
     * @return the hold to close when the export is done
     */
    public static RenderClock hold() {
        if (active != null) throw new IllegalStateException("The render clock is already held");
        RenderClock clock = new RenderClock();
        clock.save();
        active = clock;
        try {
            clock.show(0, allAnimatedSprites());
        } catch (RuntimeException | Error failure) {
            clock.close();
            throw failure;
        }
        return clock;
    }

    /** Moves to a tick, showing its frame on the given animated textures. */
    public void show(int newTick, Collection<TextureAtlasSprite> sprites) {
        tick = newTick;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld != null) {
            WorldInfo info = minecraft.theWorld.getWorldInfo();
            info.setWorldTime(BASE_TICK);
            info.incrementTotalWorldTime(BASE_TICK + newTick);
        }
        for (Object[] saved : savedCounters) {
            Field field = (Field) saved[0];
            boolean counts = (Boolean) saved[3];
            try {
                long value = counts ? BASE_TICK + newTick : 0L;
                if (field.getType() == long.class || field.getType() == Long.class) field.set(saved[1], value);
                else if (field.getType() == int.class || field.getType() == Integer.class) {
                    field.set(saved[1], (int) value);
                } else field.set(saved[1], (float) value);
            } catch (IllegalAccessException | IllegalArgumentException failure) {
                throw new IllegalStateException("Cannot set the animation counter " + field, failure);
            }
        }
        upload(sprites, newTick);
        reseedMathRandom(BASE_TICK * 31 + newTick);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        active = null;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (worldSaved && minecraft.theWorld != null) {
            WorldInfo info = minecraft.theWorld.getWorldInfo();
            info.setWorldTime(savedWorldTime);
            info.incrementTotalWorldTime(savedTotalWorldTime);
        }
        Timer timer = timer(minecraft);
        if (timer != null) timer.renderPartialTicks = savedPartialTicks;
        for (Object[] saved : savedCounters) {
            try {
                ((Field) saved[0]).set(saved[1], saved[2]);
            } catch (IllegalAccessException failure) {
                WikiShot.LOG.warn("Cannot restore the animation counter {}", saved[0], failure);
            }
        }
        savedCounters.clear();
        reseedMathRandom(System.nanoTime() ^ System.identityHashCode(this));
    }

    private void save() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld != null) {
            WorldInfo info = minecraft.theWorld.getWorldInfo();
            savedWorldTime = info.getWorldTime();
            savedTotalWorldTime = info.getWorldTotalTime();
            worldSaved = true;
        }
        Timer timer = timer(minecraft);
        if (timer != null) {
            savedPartialTicks = timer.renderPartialTicks;
            timer.renderPartialTicks = 0.0F;
        }
        for (Object[] counter : COUNTERS) {
            try {
                Class<?> owner = Class.forName((String) counter[0]);
                Field field = owner.getDeclaredField((String) counter[1]);
                field.setAccessible(true);
                Object target = null;
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    // GregTech keeps its counters on the client proxy.
                    target = Class.forName("gregtech.GTMod")
                        .getMethod("clientProxy")
                        .invoke(null);
                    if (target == null) continue;
                }
                savedCounters.add(new Object[] { field, target, field.get(target), counter[2] });
            } catch (ClassNotFoundException missingMod) {
                // The mod is not installed.
            } catch (ReflectiveOperationException | RuntimeException failure) {
                WikiShot.LOG.warn("Animation counter not held: {}.{}", counter[0], counter[1], failure);
            }
        }
    }

    private static Timer timer(Minecraft minecraft) {
        return ReflectionHelper.getPrivateValue(Minecraft.class, minecraft, "timer", "field_71428_T");
    }

    // Animated block textures.

    /** Every animated texture of the block atlas. */
    public static List<TextureAtlasSprite> allAnimatedSprites() {
        List<TextureAtlasSprite> animated = new ArrayList<>();
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!(minecraft.getTextureManager()
            .getTexture(TextureMap.locationBlocksTexture) instanceof TextureMap)) return animated;
        Map<?, ?> uploaded = ReflectionHelper.getPrivateValue(
            TextureMap.class,
            (TextureMap) minecraft.getTextureManager()
                .getTexture(TextureMap.locationBlocksTexture),
            "mapUploadedSprites",
            "field_94252_e");
        for (Object value : uploaded.values()) {
            TextureAtlasSprite sprite = (TextureAtlasSprite) value;
            if (sprite.getFrameCount() > 1 && metadata(sprite) != null) animated.add(sprite);
        }
        return animated;
    }

    /** How many ticks one loop of an animated texture takes. */
    public static int periodTicks(TextureAtlasSprite sprite) {
        AnimationMetadataSection animation = metadata(sprite);
        return (int) Math.min(Integer.MAX_VALUE, period(animation, steps(sprite, animation)));
    }

    /** The greatest common divisor of a texture's frame durations: it only changes on multiples of this. */
    public static int stepTicks(TextureAtlasSprite sprite) {
        AnimationMetadataSection animation = metadata(sprite);
        int count = steps(sprite, animation);
        int divisor = 0;
        for (int step = 0; step < count; step++) divisor = gcd(divisor, duration(animation, step));
        return Math.max(1, divisor);
    }

    /**
     * Collects the first tick of each different stored frame, even past a long initial hold. Across all sprites,
     * keeps the earliest ticks that fit the remaining comparison budget. Returns false if any tick was omitted.
     */
    public static boolean addFrameChangeTicks(TextureAtlasSprite sprite, NavigableSet<Integer> ticks, int limit) {
        AnimationMetadataSection animation = metadata(sprite);
        int count = steps(sprite, animation);
        if (count < 2) return true;
        Set<Integer> seen = new HashSet<>();
        seen.add(frameIndex(animation, 0));
        boolean complete = true;
        long tick = 0;
        for (int step = 1; step < count; step++) {
            tick += duration(animation, step - 1);
            if (!seen.add(frameIndex(animation, step))) continue;
            if (tick > Integer.MAX_VALUE || limit == 0 || ticks.size() == limit && tick > ticks.last()) return false;
            if (ticks.add((int) tick) && ticks.size() > limit) {
                ticks.pollLast();
                complete = false;
            }
        }
        return complete;
    }

    /** The stored image an animated texture shows at a tick. */
    public static int frameAt(TextureAtlasSprite sprite, int atTick) {
        AnimationMetadataSection animation = metadata(sprite);
        int count = steps(sprite, animation);
        long remaining = Math.floorMod((long) atTick, period(animation, count));
        for (int step = 0; step < count; step++) {
            remaining -= duration(animation, step);
            if (remaining < 0) return frameIndex(animation, step);
        }
        return 0;
    }

    private static long period(AnimationMetadataSection animation, int count) {
        long total = 0;
        for (int step = 0; step < count; step++) total += duration(animation, step);
        return Math.max(1L, total);
    }

    private static int steps(TextureAtlasSprite sprite, AnimationMetadataSection animation) {
        int listed = animation.getFrameCount();
        return listed == 0 ? sprite.getFrameCount() : listed;
    }

    private static int frameIndex(AnimationMetadataSection animation, int step) {
        return animation.getFrameCount() == 0 ? step : animation.getFrameIndex(step);
    }

    private static int duration(AnimationMetadataSection animation, int step) {
        return Math
            .max(1, animation.getFrameCount() == 0 ? animation.getFrameTime() : animation.getFrameTimeSingle(step));
    }

    private static AnimationMetadataSection metadata(TextureAtlasSprite sprite) {
        return ReflectionHelper
            .getPrivateValue(TextureAtlasSprite.class, sprite, "animationMetadata", "field_110982_k");
    }

    private static void upload(Collection<TextureAtlasSprite> sprites, int atTick) {
        if (sprites.isEmpty()) return;
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            for (TextureAtlasSprite sprite : sprites) {
                int frame = frameAt(sprite, atTick);
                if (frame < 0 || frame >= sprite.getFrameCount()) continue;
                int[][] pixels = sprite.getFrameTextureData(frame);
                if (pixels == null) continue;
                TextureUtil.uploadTextureMipmap(
                    pixels,
                    sprite.getIconWidth(),
                    sprite.getIconHeight(),
                    sprite.getOriginX(),
                    sprite.getOriginY(),
                    false,
                    false);
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        }
    }

    // Which of them a render drew. Angelica marks a texture whenever a block face uses it, to animate only those.

    /** Forgets which animated textures were drawn so far. */
    public static void clearSpriteMarks(Collection<TextureAtlasSprite> sprites) {
        for (TextureAtlasSprite sprite : sprites) invokeMark(sprite, "angelica$unmarkNeedsAnimationUpdate");
    }

    /** The textures drawn since {@link #clearSpriteMarks}; empty when this client does not mark them. */
    public static List<TextureAtlasSprite> markedSprites(Collection<TextureAtlasSprite> sprites) {
        List<TextureAtlasSprite> marked = new ArrayList<>();
        for (TextureAtlasSprite sprite : sprites) {
            if (Boolean.TRUE.equals(invokeMark(sprite, "angelica$needsAnimationUpdate"))) marked.add(sprite);
        }
        return marked;
    }

    private static Object invokeMark(TextureAtlasSprite sprite, String name) {
        try {
            Class<?> marks = Class.forName(SPRITE_MARKS);
            if (!marks.isInstance(sprite)) return null;
            Method method = marks.getMethod(name);
            return method.invoke(sprite);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private static void reseedMathRandom(long seed) {
        try {
            Field field = Class.forName("java.lang.Math$RandomNumberGeneratorHolder")
                .getDeclaredField("randomNumberGenerator");
            field.setAccessible(true);
            ((Random) field.get(null)).setSeed(seed);
        } catch (ReflectiveOperationException | RuntimeException closedModule) {
            // Without access the few renderers that draw from Math.random() stay random.
        }
    }

    public static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
