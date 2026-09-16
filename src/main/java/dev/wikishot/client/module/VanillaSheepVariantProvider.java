package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntitySheep;

/**
 * The sixteen vanilla fleece colours, applied through the public {@code EntitySheep#setFleeceColor(int)}.
 *
 * <p>
 * The colour identities come from the shared {@link VanillaWoolColor} table, which the wolf collar
 * variants reuse, so the two never drift apart in order or translation.
 * </p>
 *
 * <p>
 * Shearing is a second, independent axis. It is exposed as one single {@code sheared} entry rather than being
 * crossed with the sixteen colours: a sheared sheep shows no fleece at all, so sixteen sheared entries would be
 * sixteen identical images. {@code EntitySheep#setSheared(boolean)} and {@code getSheared()} are public and only
 * flip bit {@code 0x10} of DataWatcher 16, leaving the colour nibble untouched.
 * </p>
 */
public final class VanillaSheepVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Sheep";
    private static final String SHEARED_VARIANT_ID = "sheared";

    private final Map<String, Integer> colorsByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaSheepVariantProvider() {
        List<EntityVariantDescriptor> colors = new ArrayList<>();
        for (VanillaWoolColor color : VanillaWoolColor.VALUES) {
            colors.add(color(color));
        }
        colors.add(sheared());
        this.variants = Collections.unmodifiableList(colors);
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
        Integer color = colorsByVariantId.get(variant.variantId());
        if (color == null) throw new IllegalArgumentException("Unknown sheep variant: " + variant.variantId());
        EntitySheep sheep = VariantStateCheck.requireEntity(variant, EntitySheep.class, entity);
        boolean sheared = SHEARED_VARIANT_ID.equals(variant.variantId());
        sheep.setSheared(sheared);
        VariantStateCheck.requireState(variant, "sheared", sheared, sheep.getSheared());
        // Public vanilla setter; it only rewrites the fleece nibble of DataWatcher 16 and leaves the sheared bit
        // untouched. No AI, tick or world state is involved.
        sheep.setFleeceColor(color.intValue());
        VariantStateCheck.requireState(variant, "fleeceColor", color.intValue(), sheep.getFleeceColor());
    }

    /** The sheared state keeps the vanilla default white fleece underneath, which is invisible anyway. */
    private EntityVariantDescriptor sheared() {
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            SHEARED_VARIANT_ID,
            "Sheared Sheep",
            "已剪毛的羊",
            Arrays.asList(
                "Sheared Sheep",
                "已剪毛的羊",
                SHEARED_VARIANT_ID,
                BASE_ENTITY_ID,
                "sheep",
                "羊",
                "绵羊",
                "shear",
                "剪毛",
                "no wool",
                "无羊毛"),
            Arrays.asList("living", "vanilla", "variant", "sheep", "sheared"));
        colorsByVariantId.put(descriptor.variantId(), Integer.valueOf(VanillaWoolColor.VALUES[0].index));
        return descriptor;
    }

    private EntityVariantDescriptor color(VanillaWoolColor color) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                color.englishName,
                color.chineseName,
                color.id,
                BASE_ENTITY_ID,
                "sheep",
                "羊",
                "绵羊",
                "wool",
                "羊毛",
                "color " + color.index,
                "颜色 " + color.index));
        aliases.addAll(color.extraAliases());
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            color.id,
            color.englishName,
            color.chineseName,
            aliases,
            Arrays.asList("living", "vanilla", "variant", "sheep", "color"));
        colorsByVariantId.put(descriptor.variantId(), Integer.valueOf(color.index));
        return descriptor;
    }
}
