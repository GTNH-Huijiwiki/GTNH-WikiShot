package dev.wikishot.client.render;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.wikishot.WikiShot;

/**
 * Stops a third-party renderer from destroying the alpha matte of an offscreen frame.
 *
 * <h2>The defect this exists for</h2>
 *
 * <p>
 * WikiShot renders into a framebuffer whose alpha channel <em>is</em> the output: it becomes the transparency of
 * the exported PNG. In the live game that channel is meaningless — nothing reads it — so a renderer is free to
 * write whatever it likes there, and the beacon-beam idiom does exactly that. Vanilla's own
 * {@code TileEntityBeaconRenderer} (:34 and :73) calls
 * </p>
 *
 * <pre>
 * OpenGlHelper.glBlendFunc(770, 1, 1, 0); // GL_SRC_ALPHA, GL_ONE, GL_ONE, GL_ZERO
 * OpenGlHelper.glBlendFunc(770, 771, 1, 0); // GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ZERO
 * </pre>
 *
 * <p>
 * {@code OpenGlHelper.glBlendFunc} is {@code glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha)}, so
 * {@code dstAlpha = GL_ZERO} means {@code A_out = 1 * A_src + 0 * A_dst = A_src}: the beam does not composite
 * into the matte, it <strong>overwrites</strong> it with its own alpha across its whole footprint, including
 * over everything already drawn underneath. Draconic Evolution's {@code RenderTileChaosShard} copies those two
 * lines verbatim, and its beam is ten blocks tall and two wide — it covers the chaos crystal entirely, so the
 * crystal renders correctly and is then flattened to 24% opacity (the beam's own {@code alpha = 62/255}) and
 * all but vanishes against a transparent background.
 * </p>
 *
 * <h2>Why this is a flag and not a mixin</h2>
 *
 * <p>
 * Intercepting {@code OpenGlHelper.glBlendFunc} would be dead code in this environment. Angelica's class
 * transformer ({@code GLSMRedirector}) rewrites every blend-func call site in the game — {@code GL11.glBlendFunc},
 * {@code GL14.glBlendFuncSeparate}, {@code EXTBlendFuncSeparate.glBlendFuncSeparateEXT} and
 * {@code OpenGlHelper.glBlendFunc}/{@code func_148821_a} alike — to
 * {@code GLStateManager.glBlendFunc} / {@code GLStateManager.tryBlendFuncSeparate}. Nothing reaches
 * {@code OpenGlHelper} any more.
 * </p>
 *
 * <p>
 * Angelica has the identical problem in its HUD caching, which also renders to an offscreen texture where alpha
 * matters, and it already solved it at that choke point. Both entry points contain:
 * </p>
 *
 * <pre>
 * if (GLSMConfig.hudCacheOverride &amp;&amp; dstAlpha != GL_ONE_MINUS_SRC_ALPHA) {
 *     srcAlpha = GL_ONE;
 *     dstAlpha = GL_ONE_MINUS_SRC_ALPHA;
 * }
 * </pre>
 *
 * <p>
 * That is precisely the correction WikiShot needs — the alpha terms become proper {@code over} compositing
 * ({@code A_out = A_src + A_dst * (1 - A_src)}) and <strong>the RGB terms are not touched</strong>, so every
 * renderer's colour result is bit-for-bit what it asked for. So this class does not reimplement the fix; it
 * turns on the one the rendering environment already maintains, for the duration of one offscreen frame, and
 * puts the flag back afterwards.
 * </p>
 *
 * <h2>Effect on WikiShot's own blending</h2>
 *
 * <p>
 * None. Every blend function WikiShot issues itself already passes
 * {@code dstAlpha = GL_ONE_MINUS_SRC_ALPHA} and is therefore left alone by the override. The single exception is
 * {@code RegionRenderSession.applyFillLight}, which deliberately asks for {@code (GL_ZERO, GL_ONE)} to leave the
 * matte untouched; the override would rewrite that, but the very next call is
 * {@code glColorMask(true, true, true, false)}, so alpha is write-protected before anything is drawn and the
 * blend terms cannot reach it either way.
 * </p>
 *
 * <h2>Scope and failure policy</h2>
 *
 * <p>
 * The flag is read in exactly two places ({@code GLStateManager.glBlendFunc} and
 * {@code tryBlendFuncSeparate}) and written in exactly one other ({@code HUDCaching}, which brackets its own
 * pass the same way). The previous value is restored rather than a hard {@code false}, so nesting inside an
 * HUD-caching pass cannot strand the flag. Resolution is reflective, cached per class name and logged once:
 * Angelica's {@code GLSMConfig} is an internal class, not a published API, and a rename must degrade to "the
 * matte is unprotected" rather than to a crash.
 * </p>
 */
final class AlphaMatteGuard implements AutoCloseable {

    static final String GLSM_CONFIG_CLASS = "com.gtnewhorizons.angelica.glsm.hooks.GLSMConfig";
    static final String OVERRIDE_FIELD = "hudCacheOverride";
    static final String GLSM_BLEND_CLASS = "com.gtnewhorizons.angelica.glsm.GLSMBlend";
    static final String SET_OVERRIDE_METHOD = "setHudCacheOverride";

    private final Hook resolvedHook;
    private final boolean previous;
    private final boolean installed;
    private boolean closed;

    /** Installs the guard for the current offscreen frame. Never throws; an unavailable hook is a no-op. */
    static AlphaMatteGuard install() {
        return new AlphaMatteGuard(GLSM_CONFIG_CLASS, GLSM_BLEND_CLASS);
    }

    /** Package-private so a regression can point it at a class name that is deliberately absent. */
    AlphaMatteGuard(String configClassName) {
        this(configClassName, null);
    }

    AlphaMatteGuard(String configClassName, String blendClassName) {
        Hook resolved = Hook.resolve(configClassName, blendClassName);
        boolean before = false;
        boolean on = false;
        if (resolved != null) {
            try {
                before = resolved.get();
                resolved.set(true);
                on = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn(
                    "Alpha matte guard could not be installed; a beam-style renderer may flatten the frame's "
                        + "transparency: field={}.{}",
                    configClassName,
                    OVERRIDE_FIELD,
                    failure);
                resolved = null;
            }
        }
        this.resolvedHook = resolved;
        this.previous = before;
        this.installed = on;
    }

    /** True when the frame is actually protected, for diagnostics and for the regressions. */
    boolean active() {
        return installed && !closed;
    }

    /** The value the flag held before this guard, so a nested install can be shown to restore it. */
    boolean previousValue() {
        return previous;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (!installed || resolvedHook == null) return;
        try {
            resolvedHook.set(previous);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.error("Alpha matte guard could not restore {}.{}", GLSM_CONFIG_CLASS, OVERRIDE_FIELD, failure);
        }
    }

    /** Resolution, cached per class pair so an absent hook costs one lookup and one log line for the session. */
    private static final class Hook {

        private static final Map<String, Object> CACHE = new ConcurrentHashMap<>();
        private static final Object ABSENT = new Object();

        private final Field field;
        private final Method setter;

        private Hook(Field field, Method setter) {
            this.field = field;
            this.setter = setter;
        }

        boolean get() throws IllegalAccessException {
            return field.getBoolean(null);
        }

        void set(boolean value) throws ReflectiveOperationException {
            if (setter != null) {
                setter.invoke(null, Boolean.valueOf(value));
            } else {
                field.setBoolean(null, value);
            }
        }

        static Hook resolve(String configClassName, String blendClassName) {
            String key = blendClassName == null ? configClassName : configClassName + '|' + blendClassName;
            Object cached = CACHE.get(key);
            if (cached != null) return cached == ABSENT ? null : (Hook) cached;
            Object result;
            try {
                Field field = Class.forName(configClassName)
                    .getField(OVERRIDE_FIELD);
                field.setAccessible(true);
                Method setter = resolveSetter(blendClassName);
                result = new Hook(field, setter);
                WikiShot.LOG.info(
                    "Offscreen alpha matte protected through Angelica: field={}.{}, setter={}. Blend functions "
                        + "that would overwrite destination alpha are corrected to (GL_ONE, GL_ONE_MINUS_SRC_ALPHA) "
                        + "for the duration of each render; colour terms are untouched.",
                    configClassName,
                    OVERRIDE_FIELD,
                    setter != null ? blendClassName + '.' + SET_OVERRIDE_METHOD : "direct-field");
            } catch (ClassNotFoundException | NoSuchFieldException | RuntimeException | LinkageError absent) {
                result = ABSENT;
                WikiShot.LOG.warn(
                    "Offscreen alpha matte is unprotected: {}.{} not found ({}). A renderer that sets "
                        + "dstAlpha = GL_ZERO -- the vanilla beacon beam idiom -- will flatten the transparency of "
                        + "everything it covers.",
                    configClassName,
                    OVERRIDE_FIELD,
                    String.valueOf(absent));
            }
            CACHE.put(key, result);
            return result == ABSENT ? null : (Hook) result;
        }

        private static Method resolveSetter(String blendClassName) {
            if (blendClassName == null || blendClassName.isEmpty()) return null;
            try {
                Method method = Class.forName(blendClassName)
                    .getMethod(SET_OVERRIDE_METHOD, boolean.class);
                if (!Modifier.isStatic(method.getModifiers())) return null;
                method.setAccessible(true);
                return method;
            } catch (ClassNotFoundException | NoSuchMethodException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }
    }
}
