package dev.wikishot.client.module;

import net.minecraft.client.Minecraft;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.render.CameraState;

/**
 * Thin variant-aware wrapper around {@link EntityPortraitSession}.
 *
 * <p>
 * It adds no rendering behaviour of its own: the entity, the native renderer, the camera fit and the cleanup all
 * stay in the portrait session. The wrapper only carries the variant identity into the failure log so a broken
 * provider or renderer can be attributed to a module, base entity, variant and stage.
 * </p>
 */
final class EntityVariantPortraitSession implements RenderSubjectSession {

    private final EntityVariantDescriptor variant;
    private final EntityPortraitSession delegate;

    private EntityVariantPortraitSession(EntityVariantDescriptor variant, EntityPortraitSession delegate) {
        this.variant = variant;
        this.delegate = delegate;
    }

    static EntityVariantPortraitSession open(Minecraft minecraft, EntityVariantProvider provider,
        EntityVariantDescriptor variant) throws Exception {
        String[] stage = { "create-entity" };
        try {
            EntityPortraitSession delegate = EntityPortraitSession
                .openVariant(minecraft, variant.subjectId(), variant.baseEntityId(), entity -> {
                    stage[0] = "apply-variant";
                    provider.apply(variant, entity);
                    stage[0] = "prepare-session";
                });
            WikiShot.LOG.info(
                "Entity variant portrait session opened: module={}, baseEntityId={}, variantId={}, provider={}, "
                    + "renderer={}",
                EntityVariantPortraitModule.ID,
                variant.baseEntityId(),
                variant.variantId(),
                provider.getClass()
                    .getName(),
                delegate.rendererName());
            return new EntityVariantPortraitSession(variant, delegate);
        } catch (Exception failure) {
            logFailure(variant, stage[0], failure);
            throw failure;
        }
    }

    @Override
    public String subjectId() {
        return delegate.subjectId();
    }

    @Override
    public String rendererName() {
        return delegate.rendererName();
    }

    @Override
    public CameraState resolveCamera(CameraInteractionState camera, int width, int height) {
        try {
            return delegate.resolveCamera(camera, width, height);
        } catch (RuntimeException failure) {
            logFailure(variant, "resolve-camera", failure);
            throw failure;
        }
    }

    @Override
    public void render() throws Exception {
        try {
            delegate.render();
        } catch (Exception failure) {
            logFailure(variant, "render", failure);
            throw failure;
        }
    }

    @Override
    public void close() {
        delegate.close();
    }

    private static void logFailure(EntityVariantDescriptor variant, String stage, Throwable failure) {
        WikiShot.LOG.error(
            "Entity variant portrait failed: module={}, baseEntityId={}, variantId={}, subject={}, stage={}",
            EntityVariantPortraitModule.ID,
            variant.baseEntityId(),
            variant.variantId(),
            variant.subjectId(),
            stage,
            failure);
    }
}
