package dev.wikishot.client.module;

import java.lang.reflect.Method;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.world.IBlockAccess;

import dev.wikishot.WikiShot;

/**
 * The {@link RenderBlocks} the region session drives, with Angelica's Celeritas ambient-occlusion hand-off
 * switched off.
 *
 * <p>
 * Angelica mixes {@code com.gtnewhorizons.angelica.api.ExtCeleritasRenderBlocks} into vanilla
 * {@code RenderBlocks}. Its {@code angelica$shouldApplyCeleritasAO()} answers "is this RenderBlocks part of a
 * Celeritas chunk build, so that Celeritas — not the block renderer — will supply ambient occlusion and vertex
 * colour?". The mixin implements it as:
 * </p>
 *
 * <pre>
 * isRenderingByType &amp;&amp; Minecraft.isAmbientOcclusionEnabled() &amp;&amp; options().quality.useCeleritasSmoothLighting
 *     || Iris.enabled &amp;&amp; BlockRenderingSettings.INSTANCE.shouldUseSeparateAo()
 * </pre>
 *
 * <p>
 * {@code isRenderingByType} is set by the mixin's own injections around {@code renderBlockByRenderType}, which is
 * exactly how a region pass invokes third-party block renderers, and the region studio profiles force
 * {@code gameSettings.ambientOcclusion} on. So inside a region render the predicate answers <em>yes</em> even
 * though no Celeritas chunk build exists — WikiShot submits through the plain
 * {@link net.minecraft.client.renderer.Tessellator}
 * into its own framebuffer.
 * </p>
 *
 * <p>
 * A renderer that believes Celeritas is handling lighting hands its own lighting over. In GregTech all six
 * {@code SBRWorldContext.setupLightingYNeg/YPos/ZNeg/ZPos/XNeg/XPos()} start with
 * </p>
 *
 * <pre>
 * if (this.tryStartAngelicaLighting()) return this;
 * </pre>
 *
 * <p>
 * so the per-corner brightness and ambient-occlusion computation is skipped entirely. What
 * {@code tryStartAngelicaLighting()} leaves behind instead is a flat stand-in: lightness override {@code 1.0F},
 * all four AO corners {@code 1.0F}, {@code brightness = 0x00F000F0} (full bright), and a brightness plus
 * {@code setColorOpaque_F} pushed onto {@code TessellatorManager.get()}, with {@code usingCeleritas = true}.
 * {@code setupColor(...)} then still writes the face colour, but {@code usingCeleritas} makes it use lightness
 * {@code 1.0F} in place of the per-face {@code LIGHTNESS[side]} factor.
 * </p>
 *
 * <p>
 * The completion that all of this defers to is Celeritas' own chunk-meshing lighting, which never runs in an
 * offscreen region render, so the faces end up lit and coloured by a half-finished hand-off rather than by the
 * renderer's normal path.
 * </p>
 *
 * <p>
 * Answering "no" is simply the truth for this RenderBlocks instance, and it makes every such renderer fall back
 * to applying its own colour and to vanilla ambient occlusion. It is not a GregTech-specific patch: any mod using
 * the same Angelica API is covered, and nothing is forced to a fixed colour, so biome tints, grass, leaves and
 * stained glass keep their own multipliers.
 * </p>
 *
 * <p>
 * The method is deliberately declared by signature instead of {@code implements ExtCeleritasRenderBlocks}: the
 * interface only exists on {@code RenderBlocks} once Angelica's mixin has applied, so overriding by signature
 * keeps this class compilable without an Angelica API import and leaves the paired setter with the mixin's real
 * implementation. {@link #celeritasAmbientOcclusionHookPresent()} reports whether the override actually has
 * something to override.
 * </p>
 */
final class RegionRenderBlocks extends RenderBlocks {

    private static final String CELERITAS_AO_HOOK = "angelica$shouldApplyCeleritasAO";

    RegionRenderBlocks(IBlockAccess blockAccess) {
        super(blockAccess);
    }

    /**
     * Overrides Angelica's mixin method by signature. Not annotated {@code @Override} because vanilla
     * {@code RenderBlocks} does not declare it at compile time.
     */
    public boolean angelica$shouldApplyCeleritasAO() {
        return false;
    }

    /**
     * True when Angelica's mixin is present, i.e. when the override above is actually overriding something.
     *
     * <p>
     * The return type is checked as well as the name and arity: a same-named hook with a different signature
     * would not be overridden by this class, and reporting it as present would hide exactly the silent breakage
     * this check exists to catch.
     * </p>
     */
    static boolean celeritasAmbientOcclusionHookPresent() {
        for (Method method : RenderBlocks.class.getMethods()) {
            if (method.getName()
                .equals(CELERITAS_AO_HOOK) && method.getParameterTypes().length == 0
                && method.getReturnType() == boolean.class) {
                return true;
            }
        }
        return false;
    }

    /** One line per session so a future Angelica rename cannot silently turn the override into a no-op. */
    static void logCeleritasHookState(String subjectId) {
        boolean present = celeritasAmbientOcclusionHookPresent();
        if (present) {
            WikiShot.LOG.info(
                "Region renderer neutralised the Celeritas AO hand-off: subject={}, hook={}, renderBlocks={}",
                subjectId,
                CELERITAS_AO_HOOK,
                RegionRenderBlocks.class.getName());
        } else {
            WikiShot.LOG.info(
                "Region renderer found no Celeritas AO hook to neutralise; block renderers will colour their own "
                    + "vertices: subject={}, hook={}",
                subjectId,
                CELERITAS_AO_HOOK);
        }
    }
}
