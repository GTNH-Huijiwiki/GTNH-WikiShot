package dev.wikishot.client.module;

import java.util.Arrays;

import dev.wikishot.client.gui.contract.RenderModuleRegistry;

public final class WikiShotModules {

    private static final RenderModuleRegistry REGISTRY = new RenderModuleRegistry(
        Arrays.asList(
            new EntityPortraitModule(),
            new RegionRenderModule(),
            new EntityVariantPortraitModule(),
            new GtMultiblockModule(),
            new MultiblockEffectLabModule()));

    private WikiShotModules() {}

    public static RenderModuleRegistry registry() {
        return REGISTRY;
    }
}
