package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.selection.BlockPosition;

/**
 * Blood Magic's two kinds of in-world structure: every registered ritual, and the Blood Altar's upgrade tiers.
 *
 * <p>
 * Neither is copied into WikiShot. Rituals are read from the live ritual registry and each effect's own component
 * list, and the altar from the same per-tier component lists the mod validates a built altar against, so pack
 * configuration (disabled rituals, replaced pillar and cap blocks, add-on rituals) shows up as it is in this client.
 * </p>
 *
 * <p>
 * Zero hard dependency: everything is reflective, and without Blood Magic the list is empty.
 * </p>
 */
final class BloodMagicMultiblockDefinitions {

    private static final String MOD_ID = "AWWayofTime";
    private static final String PACKAGE = "WayofTime.alchemicalWizardry.";
    private static final String RITUALS_CLASS = PACKAGE + "api.rituals.Rituals";
    private static final String ALTARS_CLASS = PACKAGE + "common.bloodAltarUpgrade.UpgradedAltars";
    private static final int PLACE_FLAGS = 3;
    private static final int LOWEST_ALTAR_UPGRADE_TIER = 2;
    private static final int HIGHEST_ALTAR_TIER = 6;

    private BloodMagicMultiblockDefinitions() {}

    static List<OtherMultiblockDefinition> createAll() {
        if (!Loader.isModLoaded(MOD_ID)) return Collections.emptyList();
        List<OtherMultiblockDefinition> definitions = new ArrayList<>();
        try {
            for (int tier = LOWEST_ALTAR_UPGRADE_TIER; tier <= HIGHEST_ALTAR_TIER; tier++) {
                definitions.add(new AltarTier(tier));
            }
            definitions.addAll(rituals());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError incompatible) {
            WikiShot.LOG.warn("Blood Magic structures are unavailable with this Blood Magic version", incompatible);
        }
        return definitions;
    }

    private static List<OtherMultiblockDefinition> rituals() throws ReflectiveOperationException {
        Class<?> ritualsClass = Class.forName(RITUALS_CLASS);
        Field nameField = ritualsClass.getField("name");
        Field effectField = ritualsClass.getField("effect");
        // The registry is a HashMap; sorting by key keeps the subject list and batch order stable between runs.
        Map<?, ?> registry = (Map<?, ?>) ritualsClass.getField("ritualMap")
            .get(null);
        Map<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<?, ?> entry : registry.entrySet()) {
            sorted.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        List<OtherMultiblockDefinition> definitions = new ArrayList<>();
        for (Map.Entry<String, Object> entry : sorted.entrySet()) {
            definitions.add(
                new Ritual(
                    entry.getKey(),
                    String.valueOf(nameField.get(entry.getValue())),
                    effectField.get(entry.getValue())));
        }
        return definitions;
    }

    private static Block requireBlock(String name) {
        Block block = GameRegistry.findBlock(MOD_ID, name);
        if (block == null) throw new IllegalStateException("Blood Magic block is missing: " + name);
        return block;
    }

    private static Object read(Object target, String accessor) throws ReflectiveOperationException {
        try {
            Method method = target.getClass()
                .getMethod(accessor);
            return method.invoke(target);
        } catch (NoSuchMethodException missingMethod) {
            for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(accessor);
                    field.setAccessible(true);
                    return field.get(target);
                } catch (NoSuchFieldException ignored) {}
            }
            throw missingMethod;
        }
    }

    private static int readInt(Object target, String accessor) throws ReflectiveOperationException {
        return ((Number) read(target, accessor)).intValue();
    }

    private abstract static class Definition implements OtherMultiblockDefinition {

        @Override
        public final String modId() {
            return MOD_ID;
        }

        @Override
        public final boolean isAvailable() {
            return true;
        }

        @Override
        public final List<SubjectParameter> parameters() {
            return Collections.emptyList();
        }
    }

    /** One ritual: ritual stones carrying their rune type as metadata, around the Master Ritual Stone. */
    private static final class Ritual extends Definition {

        private final String key;
        private final String englishName;
        private final Object effect;

        private Ritual(String key, String englishName, Object effect) {
            this.key = key;
            this.englishName = englishName;
            this.effect = effect;
        }

        @Override
        public String subjectId() {
            return "bloodmagic/ritual_" + key.replaceAll("[^A-Za-z0-9._-]+", "_");
        }

        @Override
        public String englishName() {
            return englishName;
        }

        @Override
        public String chineseName() {
            String translationKey = "ritual." + key + ".name";
            String translated = StatCollector.translateToLocal(translationKey);
            return translated.equals(translationKey) ? englishName : translated;
        }

        @Override
        public String implementationClass() {
            return effect.getClass()
                .getName();
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("blood magic", "ritual", "血魔法", "仪式", key, englishName);
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("bloodmagic", "ritual", "structure");
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            Block ritualStone = requireBlock("ritualStone");
            Block masterStone = requireBlock("masterStone");
            try {
                List<?> components = (List<?>) read(effect, "getRitualComponentList");
                for (Object component : components) {
                    // Offsets are relative to the master stone, in the mod's default orientation. The rune type is
                    // the ritual stone's metadata, which is exactly what the mod's own structure check compares.
                    world.setBlock(
                        origin.x + readInt(component, "x"),
                        origin.y + readInt(component, "y"),
                        origin.z + readInt(component, "z"),
                        ritualStone,
                        readInt(component, "stoneType"),
                        PLACE_FLAGS);
                }
                world.setBlock(origin.x, origin.y, origin.z, masterStone, 0, PLACE_FLAGS);
                debugLines.add("Ritual " + key + ": " + components.size() + " ritual stones");
                if ("ARC003Enchant".equals(key)) {
                    // The ritual's own checks need more than runes: a Blood Altar directly above the stone holds the
                    // item, and a pedestal on each of the four dark stones three blocks away holds the books
                    // (RitualEffectEnchant: altar at +1 y, PEDESTAL_LOCATIONS = (+-3, +1, 0) and (0, +1, +-3)).
                    world.setBlock(origin.x, origin.y + 1, origin.z, requireBlock("Altar"), 0, PLACE_FLAGS);
                    Block pedestal = requireBlock("blockPedestal");
                    int[][] pedestals = { { 3, 0 }, { -3, 0 }, { 0, 3 }, { 0, -3 } };
                    for (int[] offset : pedestals) {
                        world.setBlock(
                            origin.x + offset[0],
                            origin.y + 1,
                            origin.z + offset[1],
                            pedestal,
                            0,
                            PLACE_FLAGS);
                    }
                    debugLines.add("Ritual " + key + ": altar and four pedestals added");
                }
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot read the structure of ritual " + key, failure);
            }
        }
    }

    /** The Blood Altar with every block its upgrade tier requires; rune slots hold blank Blood Runes. */
    private static final class AltarTier extends Definition {

        private final int tier;

        private AltarTier(int tier) {
            this.tier = tier;
        }

        @Override
        public String subjectId() {
            return "bloodmagic/blood_altar_tier_" + tier;
        }

        @Override
        public String englishName() {
            return "Blood Altar Tier " + tier;
        }

        @Override
        public String chineseName() {
            return "血之祭坛 " + tier + "阶";
        }

        @Override
        public String implementationClass() {
            return ALTARS_CLASS;
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("blood magic", "altar", "血魔法", "血之祭坛", "祭坛");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("bloodmagic", "altar", "structure");
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            try {
                List<?> components = (List<?>) Class.forName(ALTARS_CLASS)
                    .getMethod("getAltarUpgradeListForTier", int.class)
                    .invoke(null, tier);
                if (components == null || components.isEmpty()) {
                    throw new IllegalStateException("Blood Magic reports no components for altar tier " + tier);
                }
                int unrestricted = 0;
                for (Object component : components) {
                    Block block = (Block) read(component, "getBlock");
                    int metadata = readInt(component, "getMetadata");
                    if (block == null || block == Blocks.air) {
                        // The pack accepts any block here, so there is nothing to read; stone brick stands in.
                        block = Blocks.stonebrick;
                        metadata = 0;
                        unrestricted++;
                    } else if (metadata == OreDictionary.WILDCARD_VALUE) {
                        metadata = 0;
                    }
                    world.setBlock(
                        origin.x + readInt(component, "x"),
                        origin.y + readInt(component, "y"),
                        origin.z + readInt(component, "z"),
                        block,
                        metadata,
                        PLACE_FLAGS);
                }
                world.setBlock(origin.x, origin.y, origin.z, requireBlock("Altar"), 0, PLACE_FLAGS);
                debugLines.add(
                    "Altar tier " + tier
                        + ": "
                        + components.size()
                        + " components, unrestricted positions="
                        + unrestricted);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot read altar tier " + tier, failure);
            }
        }
    }
}
