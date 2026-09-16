package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityHorse;

/**
 * Vanilla horse appearances: seven coat colours crossed with five markings, plus the four non-horse types.
 *
 * <p>
 * 1.7.10 registers this entity as {@code EntityHorse} (verified against {@code EntityList}), keeps the coat in
 * the low byte and the marking in the high byte of the horse variant, and exposes both
 * {@code setHorseType(int)} and {@code setHorseVariant(int)} publicly. Saddle, armour, chest, taming, health and
 * behaviour are deliberately left at their constructed defaults.
 * </p>
 */
public final class VanillaHorseVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "EntityHorse";
    private static final int TYPE_HORSE = 0;
    private static final int MARKING_SHIFT = 8;

    private static final Appearance[] COATS = { new Appearance("white", "White", "白色"),
        new Appearance("creamy", "Creamy", "奶油色"), new Appearance("chestnut", "Chestnut", "栗色"),
        new Appearance("brown", "Brown", "棕色"), new Appearance("black", "Black", "黑色"),
        new Appearance("gray", "Gray", "灰色"), new Appearance("darkbrown", "Dark Brown", "深棕色") };

    private static final Appearance[] MARKINGS = { new Appearance("none", "No Markings", "无斑纹"),
        new Appearance("white", "White", "白色斑纹"), new Appearance("white_field", "White Field", "白色块斑"),
        new Appearance("white_dots", "White Dots", "白色斑点"), new Appearance("black_dots", "Black Dots", "黑色斑点") };

    private final Map<String, HorseAppearance> appearancesByVariantId = new LinkedHashMap<>();
    private final List<EntityVariantDescriptor> variants;

    public VanillaHorseVariantProvider() {
        List<EntityVariantDescriptor> horses = new ArrayList<>();
        for (int coat = 0; coat < COATS.length; coat++) {
            for (int marking = 0; marking < MARKINGS.length; marking++) {
                horses.add(horse(coat, marking));
            }
        }
        horses.add(specialType(1, "donkey", "Donkey", "驴"));
        horses.add(specialType(2, "mule", "Mule", "骡"));
        horses.add(specialType(3, "zombie_horse", "Zombie Horse", "僵尸马", "undead"));
        horses.add(specialType(4, "skeleton_horse", "Skeleton Horse", "骷髅马", "undead", "bone"));
        this.variants = Collections.unmodifiableList(horses);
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
        HorseAppearance appearance = appearancesByVariantId.get(variant.variantId());
        if (appearance == null) throw new IllegalArgumentException("Unknown horse variant: " + variant.variantId());
        EntityHorse horse = VariantStateCheck.requireEntity(variant, EntityHorse.class, entity);
        // Both setters are public and only rewrite DataWatcher 19/20, then drop the cached texture path so the
        // native RenderHorse rebuilds its layered texture on the next draw.
        horse.setHorseType(appearance.type);
        horse.setHorseVariant(appearance.variant);
        VariantStateCheck.requireState(variant, "horseType", appearance.type, horse.getHorseType());
        VariantStateCheck.requireState(variant, "horseVariant", appearance.variant, horse.getHorseVariant());
    }

    private EntityVariantDescriptor horse(int coat, int marking) {
        Appearance coatAppearance = COATS[coat];
        Appearance markingAppearance = MARKINGS[marking];
        boolean plain = marking == 0;
        String variantId = coatAppearance.id + "-" + markingAppearance.id;
        String englishName = plain ? coatAppearance.englishName
            : coatAppearance.englishName + ", " + markingAppearance.englishName;
        String chineseName = plain ? coatAppearance.chineseName
            : coatAppearance.chineseName + "，" + markingAppearance.chineseName;
        int packedVariant = coat | marking << MARKING_SHIFT;
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                coatAppearance.id,
                coatAppearance.englishName,
                coatAppearance.chineseName,
                markingAppearance.id,
                markingAppearance.englishName,
                markingAppearance.chineseName,
                BASE_ENTITY_ID,
                "horse",
                "马",
                "type " + TYPE_HORSE,
                "类型 " + TYPE_HORSE,
                "coat " + coat,
                "毛色 " + coat,
                "marking " + marking,
                "斑纹 " + marking,
                "variant " + packedVariant));
        return register(
            variantId,
            englishName,
            chineseName,
            aliases,
            Arrays.asList("living", "vanilla", "variant", "horse", "coat"),
            TYPE_HORSE,
            packedVariant);
    }

    private EntityVariantDescriptor specialType(int type, String variantId, String englishName, String chineseName,
        String... extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                chineseName,
                variantId,
                BASE_ENTITY_ID,
                "horse",
                "马",
                "type " + type,
                "类型 " + type,
                "variant 0"));
        aliases.addAll(Arrays.asList(extraAliases));
        return register(
            variantId,
            englishName,
            chineseName,
            aliases,
            Arrays.asList("living", "vanilla", "variant", "horse", "type"),
            type,
            0);
    }

    private EntityVariantDescriptor register(String variantId, String englishName, String chineseName,
        List<String> aliases, List<String> tags, int type, int variant) {
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        appearancesByVariantId.put(descriptor.variantId(), new HorseAppearance(type, variant));
        return descriptor;
    }

    /** One named coat colour or marking row of the vanilla texture tables. */
    private static final class Appearance {

        private final String id;
        private final String englishName;
        private final String chineseName;

        private Appearance(String id, String englishName, String chineseName) {
            this.id = id;
            this.englishName = englishName;
            this.chineseName = chineseName;
        }
    }

    /** The two native values a horse appearance needs. */
    private static final class HorseAppearance {

        private final int type;
        private final int variant;

        private HorseAppearance(int type, int variant) {
            this.type = type;
            this.variant = variant;
        }
    }
}
