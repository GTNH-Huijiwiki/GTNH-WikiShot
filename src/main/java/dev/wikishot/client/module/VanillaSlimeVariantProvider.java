package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.EntitySlime;

/**
 * The three stable vanilla slime sizes.
 *
 * <p>
 * {@code EntitySlime#setSlimeSize(int)} is protected in 1.7.10, so this provider is the one place which uses
 * reflection. It goes through {@link VariantMethodAccess}, which tries the MCP name {@code setSlimeSize} and the
 * SRG name {@code func_70799_a}; the DataWatcher layout is never touched directly, because the native setter also
 * resizes the entity, which the portrait bounds depend on.
 * </p>
 */
public final class VanillaSlimeVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Slime";

    private final VariantMethodAccess setSlimeSize = new VariantMethodAccess(
        EntitySlime.class,
        "setSlimeSize",
        "func_70799_a",
        int.class);
    private final Map<String, Integer> sizesByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaSlimeVariantProvider() {
        List<EntityVariantDescriptor> sizes = new ArrayList<>();
        sizes.add(size(1, "small", "Small", "小型", "tiny"));
        sizes.add(size(2, "medium", "Medium", "中型"));
        sizes.add(size(4, "large", "Large", "大型", "big", "huge"));
        this.variants = Collections.unmodifiableList(sizes);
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
    public void apply(EntityVariantDescriptor variant, Entity entity) throws Exception {
        Integer size = sizesByVariantId.get(variant.variantId());
        if (size == null) throw new IllegalArgumentException("Unknown slime variant: " + variant.variantId());
        EntitySlime slime = VariantStateCheck.requireEntity(variant, EntitySlime.class, entity);
        setSlimeSize.invoke(slime, Integer.valueOf(size.intValue()));
        VariantStateCheck.requireState(variant, "slimeSize", size.intValue(), slime.getSlimeSize());
    }

    private EntityVariantDescriptor size(int size, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                BASE_ENTITY_ID,
                "slime",
                "史莱姆",
                "size " + size,
                "尺寸 " + size,
                // The NBT tag stores size - 1; commands and wiki pages use that value.
                "nbt size " + (size - 1)));
        aliases.addAll(Arrays.asList(extraAliases));
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            Arrays.asList("living", "vanilla", "variant", "slime", "size", "hostile"));
        sizesByVariantId.put(descriptor.variantId(), Integer.valueOf(size));
        return descriptor;
    }
}
