package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityOcelot;

/**
 * The wild ocelot plus the three tamed cat skins.
 *
 * <p>
 * 1.7.10 registers this entity as {@code Ozelot} (class {@code EntityOcelot}), verified against
 * {@code EntityList}. Two independent public setters are used:
 * </p>
 *
 * <ul>
 * <li>{@code EntityTameable#setTamed(boolean)} flips bit {@code 0x04} of DataWatcher 16.</li>
 * <li>{@code EntityOcelot#setTameSkin(int)} writes DataWatcher 18.</li>
 * </ul>
 *
 * <p>
 * They touch different indices, so ordering is irrelevant; tamed is applied first only for readability.
 * {@code RenderOcelot.getEntityTexture} switches purely on {@code getTameSkin()} (0 ocelot, 1 black, 2 red,
 * 3 siamese) and {@code preRenderCallback} applies the 0.8x house-cat scale when {@code isTamed()}. Neither
 * reads the owner, so no owner is bound: {@code EntityTameable} keeps the owner in DataWatcher 17 as a plain
 * string which stays empty, and {@code getOwner()} would simply return null. Sitting and custom names are not
 * set.
 * </p>
 *
 * <p>
 * Names follow what the 1.7.10 textures actually depict ({@code textures/entity/cat/*.png}), not later-version
 * naming.
 * </p>
 */
public final class VanillaOcelotVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Ozelot";

    private final Map<String, CatForm> formsByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaOcelotVariantProvider() {
        List<EntityVariantDescriptor> cats = new ArrayList<>();
        cats.add(form(false, 0, "wild", "Wild Ocelot", "野生豹猫", "ocelot", "豹猫", "untamed", "野生", "yellow"));
        cats.add(form(true, 1, "black", "Black Cat", "黑猫", "tuxedo", "猫", "驯服"));
        cats.add(form(true, 2, "red", "Red Cat", "红色虎斑猫", "tabby", "orange", "橘猫", "红猫", "猫", "驯服"));
        cats.add(form(true, 3, "siamese", "Siamese Cat", "暹罗猫", "siamese", "暹罗", "猫", "驯服"));
        this.variants = Collections.unmodifiableList(cats);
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
        CatForm form = formsByVariantId.get(variant.variantId());
        if (form == null) throw new IllegalArgumentException("Unknown ocelot variant: " + variant.variantId());
        EntityOcelot ocelot = VariantStateCheck.requireEntity(variant, EntityOcelot.class, entity);
        ocelot.setTamed(form.tamed);
        ocelot.setTameSkin(form.tameSkin);
        VariantStateCheck.requireState(variant, "tamed", form.tamed, ocelot.isTamed());
        VariantStateCheck.requireState(variant, "tameSkin", form.tameSkin, ocelot.getTameSkin());
    }

    private EntityVariantDescriptor form(boolean tamed, int tameSkin, String variantId, String englishName,
        String chineseName, String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                BASE_ENTITY_ID,
                "ocelot",
                "豹猫",
                "cat",
                "skin " + tameSkin,
                "皮肤 " + tameSkin));
        // Positive flags only; a "tamed false" alias would make the wild ocelot match a "tamed" search.
        if (tamed) aliases.add("tamed");
        aliases.addAll(Arrays.asList(extraAliases));
        List<String> tags = new ArrayList<>(Arrays.asList("living", "vanilla", "variant", "ocelot"));
        tags.add(tamed ? "tamed" : "wild");
        if (tamed) tags.add("cat");
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        formsByVariantId.put(descriptor.variantId(), new CatForm(tamed, tameSkin));
        return descriptor;
    }

    /** The two independent vanilla ocelot appearance values. */
    private static final class CatForm {

        private final boolean tamed;
        private final int tameSkin;

        private CatForm(boolean tamed, int tameSkin) {
            this.tamed = tamed;
            this.tameSkin = tameSkin;
        }
    }
}
