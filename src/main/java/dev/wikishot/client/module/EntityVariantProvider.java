package dev.wikishot.client.module;

import java.util.List;

import net.minecraft.entity.Entity;

/**
 * Enumerates the deterministic variants of one base entity and configures a freshly created instance.
 *
 * <p>
 * Providers are metadata-first: {@link #variants()} must stay allocation-cheap and must never construct an
 * entity, because the GUI calls it to build the whole catalog. {@link #apply(EntityVariantDescriptor, Entity)}
 * is called exactly once per opened subject, on the Minecraft render thread, after the entity is constructed and
 * before pose freezing, bounds measurement and the native renderer lookup. Implementations may only write
 * deterministic state (public setters, DataWatcher, NBT or isolated reflection); they must not advance AI,
 * world ticks or animation timelines.
 * </p>
 */
public interface EntityVariantProvider {

    /** Registry name of the entity which every variant of this provider instantiates. */
    String baseEntityId();

    /** Stable, deterministically ordered variant metadata. Implementations must not create entities here. */
    List<EntityVariantDescriptor> variants();

    /**
     * Applies one variant to a newly created entity.
     *
     * @throws Exception when the entity type or variant data is not supported; the caller reports the failure and
     *                   aborts only this subject.
     */
    void apply(EntityVariantDescriptor variant, Entity entity) throws Exception;
}
