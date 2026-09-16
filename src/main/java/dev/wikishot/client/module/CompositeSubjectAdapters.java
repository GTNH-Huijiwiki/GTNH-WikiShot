package dev.wikishot.client.module;

import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;

import dev.wikishot.client.module.compat.twilightforest.TwilightForestCompositeSubjectAdapter;

/** Extensible compatibility dispatcher kept at the entity module boundary. */
final class CompositeSubjectAdapters implements CompositeSubjectAdapter {

    static final CompositeSubjectAdapters INSTANCE = new CompositeSubjectAdapters();

    private final TwilightForestCompositeSubjectAdapter twilightForest = new TwilightForestCompositeSubjectAdapter();
    private final CompositeSubjectAdapter fallback = CompositeSubjectAdapter.vanilla();

    private CompositeSubjectAdapters() {}

    @Override
    public Prepared prepare(Entity subject, RenderManager renderManager) {
        if (twilightForest.supports(subject)) return twilightForest.prepare(subject, renderManager);
        return fallback.prepare(subject, renderManager);
    }
}
