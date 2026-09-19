package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.monster.EntitySkeleton;

import dev.wikishot.WikiShot;

/**
 * The two skeleton types, applied through the public {@code EntitySkeleton#setSkeletonType(int)}.
 *
 * <p>
 * One instance covers one base entity id, and the rule is identical for all of them: type 0 is the default form,
 * type 1 is the wither skeleton. The default instance is the vanilla {@code Skeleton}; the additional instances
 * come from {@link #skeletonSubclassProviders()}, which finds every registered subclass of {@code EntitySkeleton}
 * in {@code EntityList}. Nothing here names a mod, and a class that is already provided is never provided twice.
 * </p>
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
 *
 * <p>
 * What this cannot promise is that a subclass draws the two types differently: the setter changes size, fire
 * immunity and the data value, but a mod's own renderer may ignore the value. That is a property of the mod's
 * renderer, not of the variant, and inspecting the produced portrait is the only way to see it.
 * </p>
 */
public final class VanillaSkeletonVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Skeleton";

    /** The variant id of the default form; existing subject ids and export names depend on it. */
    private static final String DEFAULT_VARIANT_ID = "normal";
    /** The variant id of the wither form; existing subject ids and export names depend on it. */
    private static final String WITHER_VARIANT_ID = "wither";

    private final String baseEntityId;
    private final Map<String, Integer> typesByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    /** The vanilla skeleton. */
    public VanillaSkeletonVariantProvider() {
        this(BASE_ENTITY_ID);
    }

    private VanillaSkeletonVariantProvider(String baseEntityId) {
        this.baseEntityId = baseEntityId;
        List<EntityVariantDescriptor> types = new ArrayList<>();
        types.add(type(0, DEFAULT_VARIANT_ID, "Skeleton", "骷髅", "overworld", "普通", "white"));
        types.add(type(1, WITHER_VARIANT_ID, "Wither Skeleton", "凋灵骷髅", "凋零骷髅", "nether", "下界", "black", "tall"));
        this.variants = Collections.unmodifiableList(types);
    }

    @Override
    public String baseEntityId() {
        return baseEntityId;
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

    /**
     * One provider per registered skeleton subclass, each offering the vanilla skeleton's two forms.
     *
     * <p>
     * The vanilla {@code Skeleton} is not included: it keeps the provider the module declares itself, and adding
     * it here would list the same subject id twice. For the same reason a class is only ever handed out once —
     * two registry ids pointing at one class would produce the same two portraits under two names — and the
     * registry ids are walked in ascending order so the catalog cannot drift with mod load order.
     * </p>
     *
     * <p>
     * This reads the live registry on every call rather than caching, for the reason the villager professions
     * document: entities registered after this class was first loaded still have to appear.
     * </p>
     */
    static List<EntityVariantProvider> skeletonSubclassProviders() {
        Set<String> coveredIds = new HashSet<>();
        coveredIds.add(BASE_ENTITY_ID);
        Set<Class<?>> coveredClasses = new HashSet<>();
        coveredClasses.add(EntitySkeleton.class);

        List<EntityVariantProvider> providers = new ArrayList<>();
        int skipped = 0;
        for (Map.Entry<String, Class<?>> entry : registeredSkeletonClasses().entrySet()) {
            String entityId = entry.getKey();
            Class<?> entityClass = entry.getValue();
            if (coveredIds.contains(entityId)) {
                skipped++;
                WikiShot.LOG.info(
                    "Skeleton entity keeps the provider the module declares, skipping: module={}, baseEntityId={}",
                    EntityVariantPortraitModule.ID,
                    entityId);
                continue;
            }
            if (!coveredClasses.add(entityClass)) {
                skipped++;
                WikiShot.LOG.info(
                    "Skeleton entity class is already covered under another registry id, skipping: module={}, "
                        + "baseEntityId={}, class={}",
                    EntityVariantPortraitModule.ID,
                    entityId,
                    entityClass.getName());
                continue;
            }
            coveredIds.add(entityId);
            providers.add(new VanillaSkeletonVariantProvider(entityId));
        }
        WikiShot.LOG.info(
            "Skeleton subclass variant providers resolved: module={}, providers={}, skipped={}",
            EntityVariantPortraitModule.ID,
            providers.size(),
            skipped);
        return Collections.unmodifiableList(providers);
    }

    /** Registered entity ids whose class is {@code EntitySkeleton} or a subclass, ascending by id. */
    private static Map<String, Class<?>> registeredSkeletonClasses() {
        Map<String, Class<?>> skeletons = new TreeMap<>();
        for (Object rawEntry : EntityList.stringToClassMapping.entrySet()) {
            Map.Entry<?, ?> mapping = (Map.Entry<?, ?>) rawEntry;
            if (!(mapping.getKey() instanceof String) || !(mapping.getValue() instanceof Class)) continue;
            Class<?> entityClass = (Class<?>) mapping.getValue();
            if (EntitySkeleton.class.isAssignableFrom(entityClass)) {
                skeletons.put((String) mapping.getKey(), entityClass);
            }
        }
        return skeletons;
    }

    private EntityVariantDescriptor type(int skeletonType, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                baseEntityId,
                "skeleton",
                "骷髅",
                "type " + skeletonType,
                "类型 " + skeletonType));
        aliases.addAll(Arrays.asList(extraAliases));
        List<String> tags = new ArrayList<>(
            Arrays.asList(
                "living",
                BASE_ENTITY_ID.equals(baseEntityId) ? "vanilla" : "modded",
                "variant",
                "skeleton",
                "hostile",
                "type"));
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            baseEntityId,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        typesByVariantId.put(descriptor.variantId(), Integer.valueOf(skeletonType));
        return descriptor;
    }
}
