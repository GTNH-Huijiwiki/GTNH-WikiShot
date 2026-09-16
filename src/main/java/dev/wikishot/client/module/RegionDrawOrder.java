package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;

/**
 * The declared draw order of one region frame, and the two per-pass rules that follow from it.
 *
 * <p>
 * The order is 1.7.10's own. {@code EntityRenderer.renderWorld} draws the opaque terrain, then calls
 * {@code RenderGlobal.renderEntities} for render pass 0 while depth writes are still enabled, and only then
 * disables depth writes and draws the translucent terrain, followed by a second
 * {@code renderEntities} for pass 1. An entity that sits behind glass therefore has its colour in the
 * framebuffer <em>before</em> the glass is blended over it, which is the whole reason glass looks like glass.
 * </p>
 *
 * <p>
 * WikiShot has to state that order explicitly rather than inherit it, because it drives the passes itself. A
 * region's translucent colour pass runs with {@code glDepthMask(false)} and the depth-mask pass that follows runs
 * with {@code glColorMask(false, false, false, false)}, so once the glass colour has been blended nothing later
 * in the frame can put it back: an entity drawn after it simply replaces those pixels. Declaring the order here,
 * with {@link #begin(Stage)} asserting it as the frame runs, means the sequence in
 * {@code RegionRenderSession.render()} cannot drift from the sequence the regressions check.
 * </p>
 */
final class RegionDrawOrder {

    /**
     * One stage of a region frame. <strong>Declaration order is draw order</strong> — this enum is the authority,
     * and reordering the calls in {@code render()} without reordering these constants fails
     * {@link #begin(Stage)} on the next frame.
     */
    enum Stage {
        OPAQUE_BLOCKS,
        TILE_ENTITIES_PASS_0,
        ENTITIES_PASS_0,
        TRANSLUCENT_BLOCKS,
        TILE_ENTITIES_PASS_1,
        ENTITIES_PASS_1,
        TRANSLUCENT_DEPTH_MASK,
        FILL_LIGHT
    }

    private int next;

    /** Starts a frame. Every stage has to be begun again, in order, whether or not it draws anything. */
    void reset() {
        next = 0;
    }

    void begin(Stage stage) {
        Stage[] stages = Stage.values();
        if (next >= stages.length || stages[next] != stage) {
            throw new IllegalStateException(
                "Region draw order violated: expected "
                    + (next >= stages.length ? "no further stage" : stages[next].name())
                    + ", got "
                    + stage.name());
        }
        next++;
    }

    /**
     * Whether an entity sub-pass writes depth.
     *
     * <p>
     * Pass 0 does, exactly as the opaque terrain around it does: an opaque mob has to occlude what is behind it
     * and has to be occluded by the translucent depth mask that runs at the end of the frame. Pass 1 does not,
     * because 1.7.10 wraps its second {@code renderEntities} call in the same {@code glDepthMask(false)} window
     * as the translucent terrain ({@code EntityRenderer.renderWorld}, the {@code glDepthMask(false)} before the
     * pass-1 terrain and the {@code glDepthMask(true)} after the pass-1 entities). A pass-1 entity is declaring
     * itself translucent, and a translucent surface that wrote depth would hide the translucent surfaces behind
     * it.
     * </p>
     */
    static boolean writesDepth(int entityPass) {
        return entityPass == 0;
    }

    /**
     * The entities that declare themselves part of {@code pass}, in the order they were given.
     *
     * <p>
     * The predicate is the entity's own {@code shouldRenderInPass}, the same one
     * {@code RenderGlobal.renderEntities} consults, whose vanilla default is {@code pass == 0}. An entity that
     * belongs to both passes appears in both lists and is drawn once per pass, which is what a renderer that
     * splits an opaque body from a translucent overlay expects.
     * </p>
     *
     * <p>
     * A predicate that throws puts its entity in {@code predicateFailures} and in no pass at all. Guessing a pass
     * for an entity whose own renderer contract just failed would put unknown geometry in an unknown place in the
     * frame; the caller logs it and the picture is one entity short instead.
     * </p>
     */
    static List<Entity> entitiesForPass(List<Entity> entities, int pass, Map<Entity, Throwable> predicateFailures) {
        List<Entity> forPass = new ArrayList<>();
        if (entities == null) return forPass;
        for (Entity entity : entities) {
            try {
                if (entity.shouldRenderInPass(pass)) forPass.add(entity);
            } catch (RuntimeException | LinkageError failure) {
                if (predicateFailures != null) predicateFailures.put(entity, failure);
            }
        }
        return forPass;
    }
}
