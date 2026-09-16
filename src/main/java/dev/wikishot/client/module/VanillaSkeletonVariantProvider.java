package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.EntitySkeleton;

/**
 * The two vanilla skeleton types, applied through the public {@code EntitySkeleton#setSkeletonType(int)}.
 *
 * <p>
 * The native setter writes DataWatcher 13 and resizes the entity itself (0.6 x 1.8 for a skeleton, 0.72 x 2.34
 * for a wither skeleton), so portrait framing observes the final size. {@code RenderSkeleton} picks the texture
 * and the 1.2x wither scale straight from {@code getSkeletonType()}, which needs no tick.
 * </p>
 *
 * <p>
 * Held items are deliberately left alone. A client-side {@code EntitySkeleton} constructor does not call
 * {@code setCombatTask()} (it is guarded by {@code !world.isRemote}), so both variants render empty-handed —
 * exactly like the plain Skeleton entry of the standard portrait module.
 * </p>
 */
public final class VanillaSkeletonVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Skeleton";

    private final Map<String, Integer> typesByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaSkeletonVariantProvider() {
        List<EntityVariantDescriptor> types = new ArrayList<>();
        types.add(type(0, "normal", "Skeleton", "骷髅", "overworld", "普通", "white"));
        types.add(type(1, "wither", "Wither Skeleton", "凋灵骷髅", "凋零骷髅", "nether", "下界", "black", "tall"));
        this.variants = Collections.unmodifiableList(types);
    }

    @Override
    public String baseEntityId() {
        return BASE_ENTITY_ID;
    }

    @Override
    public List<EntityVariantDescriptor> variants() {
        return variants;
    }

    @Override
    public void apply(EntityVariantDescriptor variant, Entity entity) {
        Integer skeletonType = typesByVariantId.get(variant.variantId());
        if (skeletonType == null)
            throw new IllegalArgumentException("Unknown skeleton variant: " + variant.variantId());
        EntitySkeleton skeleton = VariantStateCheck.requireEntity(variant, EntitySkeleton.class, entity);
        skeleton.setSkeletonType(skeletonType.intValue());
        VariantStateCheck.requireState(variant, "skeletonType", skeletonType.intValue(), skeleton.getSkeletonType());
    }

    private EntityVariantDescriptor type(int skeletonType, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                BASE_ENTITY_ID,
                "skeleton",
                "骷髅",
                "type " + skeletonType,
                "类型 " + skeletonType));
        aliases.addAll(Arrays.asList(extraAliases));
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            Arrays.asList("living", "vanilla", "variant", "skeleton", "hostile", "type"));
        typesByVariantId.put(descriptor.variantId(), Integer.valueOf(skeletonType));
        return descriptor;
    }
}
