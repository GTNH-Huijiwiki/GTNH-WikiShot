package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.IEntityMultiPart;

import dev.wikishot.WikiShot;

/**
 * Prepares the optional child entities which make up a native multipart entity.
 *
 * <p>
 * The module deliberately owns this hook instead of teaching the generic FBO renderer about entity types. A mod
 * can provide a more complete implementation when its parts need one safe, mod-specific preparation step (for
 * example, applying data which is normally produced by a tick). The default implementation only uses the
 * 1.7.10 {@link Entity#getParts()} contract and never advances a live entity.
 * </p>
 */
public interface CompositeSubjectAdapter {

    /**
     * Discovers and freezes the renderable child entities for a subject.
     *
     * @throws RuntimeException when the adapter cannot inspect a subject safely
     */
    Prepared prepare(Entity subject, RenderManager renderManager);

    /** Returns the no-mod-dependency adapter for the vanilla multipart contract. */
    static CompositeSubjectAdapter vanilla() {
        return VanillaCompositeSubjectAdapter.INSTANCE;
    }

    /** Returns the module dispatcher which selects optional isolated compatibility adapters. */
    static CompositeSubjectAdapter automatic() {
        return CompositeSubjectAdapters.INSTANCE;
    }

    /** Finds a renderer explicitly registered for a child class, excluding Entity's empty fallback renderer. */
    static Render findExplicitRenderer(RenderManager renderManager, Entity part) {
        if (renderManager == null || renderManager.entityRenderMap == null) return null;
        Class<?> type = part.getClass();
        while (type != null && Entity.class.isAssignableFrom(type) && type != Entity.class) {
            @SuppressWarnings("unchecked")
            Class<? extends Entity> entityType = (Class<? extends Entity>) type;
            Render renderer = renderManager.entityRenderMap.get(entityType);
            if (renderer != null) return renderer;
            type = type.getSuperclass();
        }
        return null;
    }

    /** Immutable result of one preparation attempt. */
    final class Prepared {

        private static final Prepared EMPTY = new Prepared(
            Collections.<Entity>emptyList(),
            Collections.<Part>emptyList(),
            true,
            "not a multipart entity");

        private final List<Entity> declaredParts;
        private final List<Part> renderableParts;
        private final boolean layoutReady;
        private final String diagnostic;
        private final float cameraYawOffset;

        public Prepared(List<Entity> declaredParts, List<Part> renderableParts, boolean layoutReady,
            String diagnostic) {
            this(declaredParts, renderableParts, layoutReady, diagnostic, 0.0F);
        }

        public Prepared(List<Entity> declaredParts, List<Part> renderableParts, boolean layoutReady, String diagnostic,
            float cameraYawOffset) {
            this.declaredParts = Collections.unmodifiableList(new ArrayList<>(declaredParts));
            this.renderableParts = Collections.unmodifiableList(new ArrayList<>(renderableParts));
            this.layoutReady = layoutReady;
            this.diagnostic = diagnostic;
            this.cameraYawOffset = cameraYawOffset;
        }

        public static Prepared empty() {
            return EMPTY;
        }

        public List<Entity> declaredParts() {
            return declaredParts;
        }

        public List<Part> renderableParts() {
            return renderableParts;
        }

        public boolean layoutReady() {
            return layoutReady;
        }

        public String diagnostic() {
            return diagnostic;
        }

        /** Subject-specific correction applied before the user's relative camera azimuth. */
        public float cameraYawOffset() {
            return cameraYawOffset;
        }

        public boolean isMultipart() {
            return !declaredParts.isEmpty();
        }
    }

    /** A child entity paired with the renderer explicitly registered for its class hierarchy. */
    final class Part {

        private final Entity entity;
        private final Render renderer;

        public Part(Entity entity, Render renderer) {
            this.entity = entity;
            this.renderer = renderer;
        }

        public Entity entity() {
            return entity;
        }

        public Render renderer() {
            return renderer;
        }
    }
}

/** Default adapter for Entity/IEntityMultiPart without a dependency on any mod's classes. */
final class VanillaCompositeSubjectAdapter implements CompositeSubjectAdapter {

    static final VanillaCompositeSubjectAdapter INSTANCE = new VanillaCompositeSubjectAdapter();
    private static final double POSITION_EPSILON = 0.0001D;

    private VanillaCompositeSubjectAdapter() {}

    @Override
    public Prepared prepare(Entity subject, RenderManager renderManager) {
        if (!(subject instanceof IEntityMultiPart)) return Prepared.empty();

        Entity[] parts;
        try {
            parts = subject.getParts();
        } catch (RuntimeException failure) {
            WikiShot.LOG.warn(
                "Unable to inspect multipart subject {}: {}",
                subject.getClass()
                    .getName(),
                failure.toString());
            throw failure;
        }
        if (parts == null || parts.length == 0) {
            WikiShot.LOG.debug(
                "Multipart subject {} returned no parts",
                subject.getClass()
                    .getName());
            return Prepared.empty();
        }

        List<Entity> declaredParts = new ArrayList<>();
        List<Part> renderableParts = new ArrayList<>();
        int skippedNoRenderer = 0;
        for (Entity part : parts) {
            if (part == null || part == subject) continue;
            declaredParts.add(part);
            EntityPortraitSession.freezePartEntity(part);
            Render partRenderer = CompositeSubjectAdapter.findExplicitRenderer(renderManager, part);
            if (partRenderer == null) {
                skippedNoRenderer++;
                WikiShot.LOG.debug(
                    "Multipart child has no explicitly registered renderer; skipping childClass={}, parentClass={}",
                    part.getClass()
                        .getName(),
                    subject.getClass()
                        .getName());
            } else {
                renderableParts.add(new Part(part, partRenderer));
            }
        }

        boolean hasDistinctPosition = hasDistinctPosition(subject, renderableParts);
        boolean layoutReady = renderableParts.size() <= 1 || hasDistinctPosition;
        String diagnostic = layoutReady ? "multipart layout prepared"
            : "multiple renderable parts still overlap the parent; native preparation/tick is required";
        WikiShot.LOG.info(
            "Multipart subject prepared: subjectClass={}, declaredParts={}, renderableParts={}, "
                + "skippedNoRenderer={}, layoutReady={}, diagnostic={}",
            subject.getClass()
                .getName(),
            declaredParts.size(),
            renderableParts.size(),
            skippedNoRenderer,
            layoutReady,
            diagnostic);
        return new Prepared(declaredParts, renderableParts, layoutReady, diagnostic);
    }

    private static boolean hasDistinctPosition(Entity subject, List<Part> renderableParts) {
        for (Part part : renderableParts) {
            Entity child = part.entity();
            if (Math.abs(child.posX - subject.posX) > POSITION_EPSILON
                || Math.abs(child.posY - subject.posY) > POSITION_EPSILON
                || Math.abs(child.posZ - subject.posZ) > POSITION_EPSILON) {
                return true;
            }
        }
        return false;
    }
}
