package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityPig;

/**
 * Saddled and unsaddled pig.
 *
 * <p>
 * {@code EntityPig#setSaddled(boolean)} and {@code getSaddled()} are public and only touch DataWatcher 16
 * ({@code (value & 1) != 0}). {@code RenderPig} adds the saddle as a render pass driven by {@code getSaddled()},
 * so the difference is visible with no tick, no rider and no world state.
 * </p>
 *
 * <p>
 * This is a single two-state axis, not a combination: pigs have no other discrete appearance value in 1.7.10.
 * </p>
 */
public final class VanillaPigVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Pig";

    private final Map<String, Boolean> saddledByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaPigVariantProvider() {
        List<EntityVariantDescriptor> forms = new ArrayList<>();
        forms.add(form(false, "plain", "Pig", "猪", "unsaddled", "普通"));
        forms.add(form(true, "saddled", "Saddled Pig", "有鞍的猪", "saddle", "鞍", "马鞍", "ridable"));
        this.variants = Collections.unmodifiableList(forms);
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
        Boolean saddled = saddledByVariantId.get(variant.variantId());
        if (saddled == null) throw new IllegalArgumentException("Unknown pig variant: " + variant.variantId());
        EntityPig pig = VariantStateCheck.requireEntity(variant, EntityPig.class, entity);
        pig.setSaddled(saddled.booleanValue());
        VariantStateCheck.requireState(variant, "saddled", saddled.booleanValue(), pig.getSaddled());
    }

    private EntityVariantDescriptor form(boolean saddled, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(englishName, chineseName, variantId, BASE_ENTITY_ID, "pig", "猪"));
        // Positive flags only; a "saddled false" alias would make the plain pig match a "saddled" search.
        if (saddled) aliases.add("saddled");
        aliases.addAll(Arrays.asList(extraAliases));
        List<String> tags = new ArrayList<>(Arrays.asList("living", "vanilla", "variant", "pig"));
        tags.add(saddled ? "saddled" : "plain");
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        saddledByVariantId.put(descriptor.variantId(), Boolean.valueOf(saddled));
        return descriptor;
    }
}
