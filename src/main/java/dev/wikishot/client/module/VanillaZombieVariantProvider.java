package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.EntityZombie;

/**
 * Adult/baby crossed with normal/villager, applied through the public {@code setVillager} and {@code setChild}.
 *
 * <p>
 * Both setters are plain DataWatcher writes ({@code 13} for villager, {@code 12} for child).
 * {@code setChild(true)} additionally calls {@code func_146071_k} -> {@code func_146069_a(0.5F)}, which halves
 * the entity size; the movement-speed attribute modifier inside {@code setChild} is guarded by
 * {@code !worldObj.isRemote} and is therefore skipped on the client world a portrait uses.
 * </p>
 *
 * <p>
 * {@code RenderZombie.func_82427_a} swaps {@code mainModel} between the zombie and zombie-villager models at the
 * start of every {@code doRender}, and {@code RendererLivingEntity.doRender} assigns
 * {@code mainModel.isChild = entity.isChild()} per draw, so neither flag can leak into the next preview.
 * </p>
 *
 * <p>
 * Equipment, zombie-villager conversion progress and chicken jockeys are behaviour, not appearance, and are out
 * of scope.
 * </p>
 */
public final class VanillaZombieVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Zombie";

    private final Map<String, ZombieForm> formsByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaZombieVariantProvider() {
        List<EntityVariantDescriptor> forms = new ArrayList<>();
        forms.add(form(false, false, "adult", "Zombie", "成年僵尸", "grown", "成年"));
        forms.add(form(false, true, "adult_villager", "Zombie Villager", "成年僵尸村民", "villager", "村民"));
        forms.add(form(true, false, "baby", "Baby Zombie", "小僵尸", "baby", "child", "幼年", "婴儿"));
        forms.add(
            form(
                true,
                true,
                "baby_villager",
                "Baby Zombie Villager",
                "小僵尸村民",
                "baby",
                "child",
                "villager",
                "幼年",
                "村民"));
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
        ZombieForm form = formsByVariantId.get(variant.variantId());
        if (form == null) throw new IllegalArgumentException("Unknown zombie variant: " + variant.variantId());
        EntityZombie zombie = VariantStateCheck.requireEntity(variant, EntityZombie.class, entity);
        // Villager first: it is a pure DataWatcher flag. setChild is applied last because it is the call which
        // resizes the entity, and the portrait session measures bounds after this method returns.
        zombie.setVillager(form.villager);
        zombie.setChild(form.child);
        VariantStateCheck.requireState(variant, "villager", form.villager, zombie.isVillager());
        VariantStateCheck.requireState(variant, "child", form.child, zombie.isChild());
    }

    private EntityVariantDescriptor form(boolean child, boolean villager, String variantId, String englishName,
        String chineseName, String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays
                .asList(englishName, chineseName, variantId, BASE_ENTITY_ID, "zombie", "僵尸", child ? "baby" : "adult"));
        // Only positive flags become aliases: a "villager false" alias would make a plain zombie match a search
        // for "villager", because the shared subject search is a substring match.
        if (villager) aliases.add("zombie villager");
        aliases.addAll(Arrays.asList(extraAliases));
        List<String> tags = new ArrayList<>(
            Arrays.asList("living", "vanilla", "variant", "zombie", "hostile", child ? "baby" : "adult"));
        if (villager) tags.add("villager");
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        formsByVariantId.put(descriptor.variantId(), new ZombieForm(child, villager));
        return descriptor;
    }

    /** The two independent vanilla zombie appearance flags. */
    private static final class ZombieForm {

        private final boolean child;
        private final boolean villager;

        private ZombieForm(boolean child, boolean villager) {
            this.child = child;
            this.villager = villager;
        }
    }
}
