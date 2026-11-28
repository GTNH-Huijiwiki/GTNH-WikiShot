package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RenderVillager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.util.ResourceLocation;

import cpw.mods.fml.common.registry.VillagerRegistry;
import dev.wikishot.WikiShot;

/**
 * Villager professions: the five vanilla ones plus whatever the running pack registered.
 *
 * <p>
 * Enumeration is dynamic on purpose. Profession ids are not a fixed vanilla table in a modpack — several GTNH
 * mods read theirs from their own config (observed in this pack: Thaumcraft wizard 190 / banker 191, Forbidden
 * Magic 666, Witchery apothecary 2435, OpenBlocks radio 6156), so any hard-coded list would be wrong for a
 * different pack or even a different config of the same pack.
 * </p>
 *
 * <p>
 * The whole chain is public Forge/vanilla API, so no reflection is needed:
 * </p>
 *
 * <ul>
 * <li>{@code VillagerRegistry.getRegisteredVillagers()} returns the ids mods passed to
 * {@code registerVillagerId(int)}. It is backed by an {@code ArrayList}, but this provider sorts by id anyway so
 * the catalog order cannot drift with load order.</li>
 * <li>{@code VillagerRegistry.getVillagerSkin(id, defaultSkin)} resolves the skin a mod registered with
 * {@code registerVillagerSkin(int, ResourceLocation)}, or returns the supplied default.</li>
 * <li>{@code RenderVillager.getEntityTexture} switches on {@code getProfession()}: cases 0..4 are the hard-coded
 * vanilla textures and <em>default</em> delegates to {@code VillagerRegistry.getVillagerSkin(profession,
 * villager.png)}. So this provider resolves exactly what the native renderer will draw.</li>
 * </ul>
 *
 * <p>
 * Two kinds of entry are deliberately dropped, because both would only add duplicate images:
 * </p>
 *
 * <ul>
 * <li>A registered id with no registered skin — {@code getVillagerSkin} hands back the plain villager texture —
 * <em>while the villager renderer is still vanilla {@code RenderVillager}</em>. A mod that replaces the renderer
 * decides the look itself: Village Names registers id 5 without a skin, then its {@code RenderVillagerModern}
 * checks {@code getProfession() == 5} and layers {@code profession/nitwit.png}. Dropping the id there would drop
 * a profession the player can see.</li>
 * <li>A second id that resolves to a skin another id already claimed.</li>
 * </ul>
 *
 * <p>
 * Trades and careers are not an appearance axis in 1.7.10 — {@code RenderVillager} never looks at them — so they
 * produce no entries.
 * </p>
 */
public final class VanillaVillagerVariantProvider implements EntityVariantProvider {

    static final String BASE_ENTITY_ID = "Villager";
    /** The texture {@code RenderVillager} falls back to when a profession registered no skin of its own. */
    private static final ResourceLocation DEFAULT_SKIN = new ResourceLocation("textures/entity/villager/villager.png");

    private static final VanillaProfession[] VANILLA = { new VanillaProfession(0, "farmer", "Farmer", "农民"),
        new VanillaProfession(1, "librarian", "Librarian", "图书管理员"), new VanillaProfession(2, "priest", "Priest", "牧师"),
        new VanillaProfession(3, "blacksmith", "Blacksmith", "铁匠"),
        new VanillaProfession(4, "butcher", "Butcher", "屠夫") };

    /**
     * Post-1.14 vanilla profession ids that 1.7.10 lacks and mods backport under the vanilla name, used only to
     * name an id that has no skin of its own. Translated through {@code entity.Villager.<name>}.
     */
    private static final Map<Integer, String> BACKPORTED = Collections.singletonMap(Integer.valueOf(5), "nitwit");

    private final Map<String, Integer> professionsByVariantId = new LinkedHashMap<>();
    private List<EntityVariantDescriptor> cachedVariants = Collections.emptyList();
    private int cachedRegisteredCount = -1;

    @Override
    public String baseEntityId() {
        return BASE_ENTITY_ID;
    }

    /**
     * Rebuilds only when the registry actually grew, so repeated catalog snapshots stay cheap while a profession
     * registered after this provider was constructed is still picked up. Nothing here creates an entity.
     */
    @Override
    public List<EntityVariantDescriptor> variants() {
        int registered = registeredProfessionCount();
        if (registered == cachedRegisteredCount) return cachedVariants;
        cachedRegisteredCount = registered;
        cachedVariants = buildVariants();
        return cachedVariants;
    }

    @Override
    public void apply(EntityVariantDescriptor variant, Entity entity) {
        Integer profession = professionsByVariantId.get(variant.variantId());
        if (profession == null) {
            throw new IllegalArgumentException("Unknown villager variant: " + variant.variantId());
        }
        EntityVillager villager = VariantStateCheck.requireEntity(variant, EntityVillager.class, entity);
        // The profession is a plain DataWatcher value which the native RenderVillager reads for its texture.
        // Nothing here advances trading, AI or animation state.
        villager.setProfession(profession.intValue());
        VariantStateCheck.requireState(variant, "profession", profession.intValue(), villager.getProfession());
    }

    private static int registeredProfessionCount() {
        try {
            return VillagerRegistry.getRegisteredVillagers()
                .size();
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn(
                "Villager registry unavailable, falling back to the vanilla professions only: module={}, error={}",
                EntityVariantPortraitModule.ID,
                failure.toString());
            return 0;
        }
    }

    private List<EntityVariantDescriptor> buildVariants() {
        professionsByVariantId.clear();
        List<EntityVariantDescriptor> variants = new ArrayList<>();
        Set<String> claimedSkins = new LinkedHashSet<>();
        Set<String> usedVariantIds = new LinkedHashSet<>();

        for (VanillaProfession profession : VANILLA) {
            claimedSkins.add(vanillaSkinKey(profession.id));
            usedVariantIds.add(profession.variantId);
            variants.add(
                register(
                    profession.variantId,
                    profession.englishName,
                    profession.chineseName,
                    profession.id,
                    "minecraft",
                    "textures/entity/villager/" + profession.variantId + ".png",
                    vanillaAliases(profession)));
        }

        int skipped = 0;
        for (Map.Entry<Integer, ResourceLocation> entry : moddedProfessionsById().entrySet()) {
            int id = entry.getKey()
                .intValue();
            ResourceLocation skin = entry.getValue();
            boolean ownSkin = !DEFAULT_SKIN.equals(skin);
            String skinKey = ownSkin ? skin.getResourceDomain() + ':' + skin.getResourcePath() : "profession:" + id;
            if (!claimedSkins.add(skinKey)) {
                skipped++;
                WikiShot.LOG.info(
                    "Skipping villager profession with an already claimed skin: module={}, profession={}, skin={}",
                    EntityVariantPortraitModule.ID,
                    id,
                    skinKey);
                continue;
            }
            String backported = BACKPORTED.get(Integer.valueOf(id));
            String name = ownSkin ? skinName(skin) : backported != null ? backported : "profession_" + id;
            String variantId = uniqueVariantId(
                ownSkin ? skin.getResourceDomain() + "_" + name : name,
                id,
                usedVariantIds);
            String englishName = humanize(name);
            String chineseName = ownSkin ? localizedName(skin) : translate("entity.Villager." + name);
            variants.add(
                register(
                    variantId,
                    englishName,
                    chineseName,
                    id,
                    skin.getResourceDomain(),
                    skin.getResourcePath(),
                    moddedAliases(skin, id)));
        }

        WikiShot.LOG.info(
            "Villager profession catalog built: module={}, vanilla={}, modded={}, skippedDuplicateOrDefault={}, "
                + "registryIds={}",
            EntityVariantPortraitModule.ID,
            VANILLA.length,
            variants.size() - VANILLA.length,
            skipped,
            cachedRegisteredCount);
        return Collections.unmodifiableList(variants);
    }

    /**
     * Resolves every registered profession id to the skin the native renderer would use, dropping the ones that
     * fall back to the default villager texture. The {@link TreeMap} gives a deterministic ascending-id order
     * regardless of mod load order.
     */
    private static Map<Integer, ResourceLocation> moddedProfessionsById() {
        Map<Integer, ResourceLocation> resolved = new TreeMap<>();
        boolean villagerRendererReplaced = villagerRendererReplaced();
        Collection<Integer> registered;
        try {
            registered = VillagerRegistry.getRegisteredVillagers();
        } catch (RuntimeException | LinkageError failure) {
            return resolved;
        }
        for (Integer id : registered) {
            if (id == null || id.intValue() <= 4) continue;
            try {
                ResourceLocation skin = VillagerRegistry.getVillagerSkin(id.intValue(), DEFAULT_SKIN);
                if ((skin == null || DEFAULT_SKIN.equals(skin)) && villagerRendererReplaced) {
                    resolved.put(id, DEFAULT_SKIN);
                    continue;
                }
                if (skin == null || DEFAULT_SKIN.equals(skin)) {
                    WikiShot.LOG.info(
                        "Villager profession has no own skin and would duplicate the default villager: module={}, "
                            + "profession={}",
                        EntityVariantPortraitModule.ID,
                        id);
                    continue;
                }
                resolved.put(id, skin);
            } catch (RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn(
                    "Villager profession skin lookup failed, skipping: module={}, profession={}, error={}",
                    EntityVariantPortraitModule.ID,
                    id,
                    failure.toString());
            }
        }
        return resolved;
    }

    /** Whether a mod replaced the villager renderer, in which case the registry skin is not what gets drawn. */
    private static boolean villagerRendererReplaced() {
        try {
            Object renderer = RenderManager.instance.getEntityClassRenderObject(EntityVillager.class);
            return renderer != null && renderer.getClass() != RenderVillager.class;
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }

    private EntityVariantDescriptor register(String variantId, String englishName, String chineseName, int profession,
        String sourceId, String skinPath, List<String> extraAliases) {
        List<String> aliases = new ArrayList<>(
            Arrays.asList(
                englishName,
                variantId,
                BASE_ENTITY_ID,
                "villager",
                "村民",
                sourceId,
                skinPath,
                "profession " + profession,
                "职业 " + profession,
                Integer.toString(profession)));
        if (!chineseName.isEmpty()) aliases.add(chineseName);
        aliases.addAll(extraAliases);
        List<String> tags = new ArrayList<>(Arrays.asList("living", "variant", "villager", "profession"));
        tags.add("minecraft".equals(sourceId) ? "vanilla" : "modded");
        EntityVariantDescriptor descriptor = new EntityVariantDescriptor(
            BASE_ENTITY_ID,
            variantId,
            englishName,
            chineseName,
            aliases,
            tags);
        professionsByVariantId.put(descriptor.variantId(), Integer.valueOf(profession));
        return descriptor;
    }

    private static List<String> vanillaAliases(VanillaProfession profession) {
        if (profession.id == 3) return Arrays.asList("smith", "armorer");
        if (profession.id == 0) return Arrays.asList("crops", "wheat");
        if (profession.id == 1) return Arrays.asList("library", "book");
        if (profession.id == 2) return Arrays.asList("cleric", "purple");
        return Arrays.asList("leatherworker", "apron");
    }

    private static List<String> moddedAliases(ResourceLocation skin, int profession) {
        return Arrays.asList(
            skin.getResourceDomain(),
            skinName(skin),
            skin.getResourceDomain() + ':' + skin.getResourcePath(),
            "modded",
            "id " + profession);
    }

    /**
     * Prefers the skin name over the numeric id so the subject id survives a config change that renumbers the
     * profession, and prefixes the resource domain so two packs cannot collide on a bare name.
     */
    private static String uniqueVariantId(String name, int profession, Set<String> used) {
        String base = sanitize(name);
        if (base.isEmpty()) base = "profession";
        String candidate = base;
        if (!used.add(candidate)) {
            candidate = sanitize(base + "_p" + profession);
            int suffix = 2;
            while (!used.add(candidate)) candidate = sanitize(base + "_p" + profession + "_" + suffix++);
        }
        return candidate;
    }

    /**
     * Uses a real localisation when the pack ships one, and returns an empty string otherwise so the catalog
     * falls back to the English name. Inventing a translation would be worse than showing English.
     */
    private static String localizedName(ResourceLocation skin) {
        String name = skinName(skin);
        for (String key : new String[] { "entity." + skin.getResourceDomain() + "." + name + ".name",
            "entity." + name + ".name", "entity.villager." + name }) {
            String translated = translate(key);
            if (!translated.isEmpty()) return translated;
        }
        return "";
    }

    private static String translate(String key) {
        try {
            String translated = I18n.format(key);
            return translated.equals(key) ? "" : translated.trim();
        } catch (RuntimeException | LinkageError failure) {
            // I18n throws while the client locale is still null. A missing translation must never cost the
            // whole catalog, so fall through to the English name.
            return "";
        }
    }

    private static String vanillaSkinKey(int profession) {
        String[] names = { "farmer", "librarian", "priest", "smith", "butcher" };
        return "minecraft:textures/entity/villager/" + names[profession] + ".png";
    }

    private static String skinName(ResourceLocation skin) {
        String path = skin.getResourcePath();
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        int start = slash + 1;
        int end = dot > start ? dot : path.length();
        return start < end ? path.substring(start, end) : path;
    }

    private static String sanitize(String value) {
        String safe = value.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9_.-]+", "_");
        return safe.replaceAll("^_+|_+$", "");
    }

    private static String humanize(String value) {
        String spaced = value.replace('_', ' ')
            .replace('-', ' ')
            .replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ")
            .trim();
        if (spaced.isEmpty()) return value;
        StringBuilder out = new StringBuilder(spaced.length());
        boolean capitalize = true;
        for (int index = 0; index < spaced.length(); index++) {
            char character = spaced.charAt(index);
            out.append(capitalize ? Character.toUpperCase(character) : character);
            capitalize = character == ' ';
        }
        return out.toString();
    }

    /** One hard-coded vanilla profession; its subject id must stay stable for existing presets and exports. */
    private static final class VanillaProfession {

        private final int id;
        private final String variantId;
        private final String englishName;
        private final String chineseName;

        private VanillaProfession(int id, String variantId, String englishName, String chineseName) {
            this.id = id;
            this.variantId = variantId;
            this.englishName = englishName;
            this.chineseName = chineseName;
        }
    }
}
