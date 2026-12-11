package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.selection.BlockPosition;

/**
 * Structures of mods that are neither GregTech nor Thaumcraft/Blood Magic: Railcraft, Botania, Applied Energistics 2,
 * Tinkers' Construct, Forestry, Draconic Evolution, IndustrialCraft 2, Witchery and the Blood Magic plinth. Each
 * structure is placed with the mod's own helper where it has one, and block by block from the mod's validity check
 * otherwise. Everything is reached by reflection or the block registry, so a missing mod only hides its structures.
 */
final class ModStructureDefinitions {

    private static final int FLAGS = 3;
    private static final String PARAM_STATE = "state";
    private static final String STATE_STRUCTURE = "structure";
    private static final String STATE_RUNNING = "running";
    private static final String PARAM_SIZE = "size";
    private static final String SIZE_MIN = "min";
    private static final String SIZE_MAX = "max";

    private ModStructureDefinitions() {}

    @FunctionalInterface
    private interface Builder {

        void build(World world, int ox, int oy, int oz, List<String> debug) throws Exception;
    }

    private static final class Def implements OtherMultiblockDefinition {

        private final String id;
        private final String mod;
        private final String en;
        private final String zh;
        private final String impl;
        private final List<String> aliases;
        private final String[] requiredBlocks;
        private final Builder builder;
        private Builder running;
        private Builder runningLargest;
        private Builder largest;
        private String choiceParameter;
        private String[] choiceIds;
        private String[] choiceLabels;
        private Builder[] choiceBuilders;

        Def(String id, String mod, String en, String zh, String impl, List<String> aliases, String[] requiredBlocks,
            Builder builder) {
            this.id = id;
            this.mod = mod;
            this.en = en;
            this.zh = zh;
            this.impl = impl;
            this.aliases = aliases;
            this.requiredBlocks = requiredBlocks;
            this.builder = builder;
        }

        @Override
        public String subjectId() {
            return id;
        }

        @Override
        public String modId() {
            return mod;
        }

        @Override
        public String englishName() {
            return en;
        }

        @Override
        public String chineseName() {
            return zh;
        }

        @Override
        public String implementationClass() {
            return impl;
        }

        @Override
        public List<String> searchAliases() {
            return aliases;
        }

        @Override
        public List<String> tags() {
            return Arrays.asList(mod, "multiblock", "structure");
        }

        @Override
        public boolean isAvailable() {
            if (!Loader.isModLoaded(mod)) return false;
            for (String name : requiredBlocks) {
                if (name.indexOf(':') > 0 && findBlock(name) == null) return false;
                if (name.indexOf(':') < 0) {
                    try {
                        Class.forName(name);
                    } catch (ClassNotFoundException | LinkageError e) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** Adds the powered-on picture of this structure; the plain structure stays the default. */
        Def withRunning(Builder runningBuilder) {
            this.running = runningBuilder;
            return this;
        }

        /** The powered-on picture of the largest size, when it differs from the smallest one's. */
        Def withRunningLargest(Builder runningLargestBuilder) {
            this.runningLargest = runningLargestBuilder;
            return this;
        }

        /** Adds the largest size the mod's own check accepts; the default build is then the smallest. */
        Def withLargest(Builder largestBuilder) {
            this.largest = largestBuilder;
            return this;
        }

        /** Several unrelated layouts of one machine, chosen by an enum parameter; the first one is the default. */
        Def withChoices(String parameter, String[] ids, String[] labels, Builder[] builders) {
            this.choiceParameter = parameter;
            this.choiceIds = ids;
            this.choiceLabels = labels;
            this.choiceBuilders = builders;
            return this;
        }

        @Override
        public List<SubjectParameter> parameters() {
            List<SubjectParameter> list = new ArrayList<>();
            if (choiceParameter != null) {
                List<SubjectParameterOption> options = new ArrayList<>();
                for (int i = 0; i < choiceIds.length; i++)
                    options.add(new SubjectParameterOption(choiceIds[i], choiceLabels[i]));
                list.add(
                    SubjectParameter
                        .enumeration(choiceParameter, choiceParameter, choiceParameter, options, choiceIds[0]));
            }
            if (largest != null) {
                list.add(
                    SubjectParameter.enumeration(
                        PARAM_SIZE,
                        "Size",
                        "Smallest or largest structure the mod accepts",
                        Arrays.asList(
                            new SubjectParameterOption(SIZE_MIN, "Smallest"),
                            new SubjectParameterOption(SIZE_MAX, "Largest")),
                        SIZE_MIN));
            }
            if (running != null) {
                list.add(
                    SubjectParameter.enumeration(
                        PARAM_STATE,
                        "State",
                        "Structure as built, or powered on",
                        Arrays.asList(
                            new SubjectParameterOption(STATE_STRUCTURE, "Structure"),
                            new SubjectParameterOption(STATE_RUNNING, "Running")),
                        STATE_STRUCTURE));
            }
            return list;
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            try {
                Builder base = builder;
                if (choiceParameter != null) {
                    String wanted = parameterValues.get(choiceParameter);
                    for (int i = 0; i < choiceIds.length; i++) {
                        if (choiceIds[i].equals(wanted)) base = choiceBuilders[i];
                    }
                    if (wanted == null) base = choiceBuilders[0];
                }
                boolean wantsMax = largest != null && SIZE_MAX.equals(parameterValues.get(PARAM_SIZE));
                boolean wantsRunning = running != null && STATE_RUNNING.equals(parameterValues.get(PARAM_STATE));
                Builder chosen = wantsRunning ? (wantsMax && runningLargest != null ? runningLargest : running)
                    : wantsMax ? largest : base;
                chosen.build(world, origin.x, origin.y, origin.z, debugLines);
            } catch (Exception failure) {
                Throwable cause = failure instanceof InvocationTargetException && failure.getCause() != null
                    ? failure.getCause()
                    : failure;
                throw new IllegalStateException("Cannot build " + id + ": " + cause, cause);
            }
            WikiShot.LOG.info("Structure built: {}", id);
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------------------

    /** {@code modid:name}, as in {@link GameRegistry#findBlock}. */
    static Block findBlock(String qualified) {
        int colon = qualified.indexOf(':');
        return GameRegistry.findBlock(qualified.substring(0, colon), qualified.substring(colon + 1));
    }

    private static Block require(String qualified) {
        Block block = findBlock(qualified);
        if (block == null) throw new IllegalStateException("Missing block " + qualified);
        return block;
    }

    private static void set(World world, int x, int y, int z, Block block, int meta) {
        world.setBlock(x, y, z, block, meta, FLAGS);
    }

    /** Calls a public or private static method by name and argument count, boxing the arguments as given. */
    private static Object callStatic(String className, String method, Object... args) throws Exception {
        Class<?> type = Class.forName(className);
        for (Method candidate : type.getDeclaredMethods()) {
            if (!candidate.getName()
                .equals(method) || candidate.getParameterTypes().length != args.length
                || !Modifier.isStatic(candidate.getModifiers())) continue;
            candidate.setAccessible(true);
            return candidate.invoke(null, args);
        }
        throw new NoSuchMethodException(className + "." + method);
    }

    private static Object staticField(String className, String field) throws Exception {
        Field f = Class.forName(className)
            .getDeclaredField(field);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Object callMethod(Object target, String method, Object... args) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Method candidate : type.getDeclaredMethods()) {
                if (!candidate.getName()
                    .equals(method) || candidate.getParameterTypes().length != args.length) continue;
                candidate.setAccessible(true);
                return candidate.invoke(target, args);
            }
        }
        throw new NoSuchMethodException(target.getClass() + "." + method);
    }

    private static Object field(Object target, String name) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field f = type.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field f = type.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    /**
     * Runs Railcraft's structure test on every multiblock tile near the origin, which is what its server tick does and
     * what makes the blocks show their formed faces.
     */
    private static void formRailcraft(World world, int ox, int oy, int oz, List<String> debug) throws Exception {
        Class<?> multi = Class.forName("mods.railcraft.common.blocks.machine.TileMultiBlock");
        Method test = multi.getDeclaredMethod("testIfMasterBlock");
        test.setAccessible(true);
        int tested = 0;
        for (int dx = -12; dx <= 12; dx++) {
            for (int dy = -4; dy <= 12; dy++) {
                for (int dz = -12; dz <= 12; dz++) {
                    TileEntity tile = world.getTileEntity(ox + dx, oy + dy, oz + dz);
                    if (tile != null && multi.isInstance(tile)) {
                        test.invoke(tile);
                        tested++;
                    }
                }
            }
        }
        debug.add("Railcraft multiblock tiles tested: " + tested);
    }

    private static void placeBoiler(World w, int x, int y, int z, List<String> d, String type, boolean fluid,
        boolean high, int width, int height) throws Exception {
        if (fluid) {
            callStatic(type, "placeFluidBoiler", w, x, y, z, width, height, high, 0, null);
        } else {
            callStatic(type, "placeSolidBoiler", w, x, y, z, width, height, high, 0, new ArrayList<Object>());
        }
        formRailcraft(w, x, y, z, d);
    }

    private static Def railcraft(String id, String en, String zh, String impl, List<String> aliases, Builder builder) {
        return new Def(id, "Railcraft", en, zh, impl, aliases, new String[] { impl }, builder);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Registry
    // ---------------------------------------------------------------------------------------------------------

    static List<OtherMultiblockDefinition> createAll() {
        List<OtherMultiblockDefinition> all = new ArrayList<>();
        addRailcraft(all);
        addBotania(all);
        addAe2(all);
        addMisc(all);
        return Collections.unmodifiableList(all);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Railcraft
    // ---------------------------------------------------------------------------------------------------------

    private static void addRailcraft(List<OtherMultiblockDefinition> all) {
        String alpha = "mods.railcraft.common.blocks.machine.alpha.";
        String beta = "mods.railcraft.common.blocks.machine.beta.";
        all.add(
            railcraft(
                "railcraft/coke_oven",
                "Coke Oven",
                "焦炉",
                alpha + "TileCokeOven",
                Arrays.asList("coke oven", "railcraft coke oven"),
                (w, x, y, z, d) -> {
                    callStatic(alpha + "TileCokeOven", "placeCokeOven", w, x, y, z, 0, null, null);
                    formRailcraft(w, x, y, z, d);
                }));
        all.add(
            railcraft(
                "railcraft/water_tank",
                "Water Tank",
                "集水器",
                alpha + "TileTankWater",
                Arrays.asList("water tank"),
                (w, x, y, z, d) -> {
                    callStatic(alpha + "TileTankWater", "placeWaterTank", w, x, y, z, 0);
                    formRailcraft(w, x, y, z, d);
                }));
        all.add(
            railcraft(
                "railcraft/steam_oven",
                "Steam Oven",
                "蒸汽炉",
                alpha + "TileSteamOven",
                Arrays.asList("steam oven"),
                (w, x, y, z, d) -> {
                    callStatic(alpha + "TileSteamOven", "placeSteamOven", w, x, y, z, null, null);
                    formRailcraft(w, x, y, z, d);
                }));
        all.add(
            railcraft(
                "railcraft/blast_furnace",
                "Advanced Coke Oven",
                "高级焦炉",
                alpha + "TileBlastFurnace",
                Arrays.asList("railcraft blast furnace", "advanced coke oven", "高炉"),
                (w, x, y, z, d) -> {
                    callStatic(alpha + "TileBlastFurnace", "placeBlastFurnace", w, x, y, z, null, null, null);
                    formRailcraft(w, x, y, z, d);
                }));
        all.add(
            railcraft(
                "railcraft/rock_crusher",
                "Rock Crusher",
                "碎石机",
                alpha + "TileRockCrusher",
                Arrays.asList("rock crusher"),
                (w, x, y, z, d) -> {
                    callStatic(alpha + "TileRockCrusher", "placeRockCrusher", w, x, y, z, 0, null, null);
                    formRailcraft(w, x, y, z, d);
                }));
        String[][] boilers = { { "solid_low", "Solid Fuel Boiler (Low Pressure)", "固态燃料锅炉（低压）", "false" },
            { "solid_high", "Solid Fuel Boiler (High Pressure)", "固态燃料锅炉（高压）", "true" },
            { "fluid_low", "Liquid Fuel Boiler (Low Pressure)", "液态燃料锅炉（低压）", "false" },
            { "fluid_high", "Liquid Fuel Boiler (High Pressure)", "液态燃料锅炉（高压）", "true" } };
        for (String[] boiler : boilers) {
            boolean fluid = boiler[0].startsWith("fluid");
            boolean high = Boolean.parseBoolean(boiler[3]);
            String type = fluid ? "TileBoilerFireboxFluid" : "TileBoilerFireboxSolid";
            all.add(
                railcraft(
                    "railcraft/boiler_" + boiler[0],
                    boiler[1],
                    boiler[2],
                    beta + type,
                    Arrays.asList("boiler", "锅炉"),
                    (w, x, y, z, d) -> placeBoiler(w, x, y, z, d, beta + type, fluid, high, 1, 1))
                        .withLargest((w, x, y, z, d) -> placeBoiler(w, x, y, z, d, beta + type, fluid, high, 3, 4)));
        }
        String[][] tanks = { { "iron", "Iron Tank", "铁制储罐", "placeIronTank" },
            { "steel", "Steel Tank", "钢制储罐", "placeSteelTank" } };
        for (String[] tank : tanks) {
            all.add(
                railcraft(
                    "railcraft/tank_" + tank[0],
                    tank[1],
                    tank[2],
                    beta + "TileTankBase",
                    Arrays.asList("tank"),
                    (w, x, y, z, d) -> {
                        callStatic(beta + "TileTankBase", tank[3], w, x, y, z, 0, null);
                        formRailcraft(w, x, y, z, d);
                    }).withLargest((w, x, y, z, d) -> {
                        // Pattern 19 is the 9x9 footprint at the greatest height (patterns run width by width, five
                        // heights each).
                        callStatic(beta + "TileTankBase", tank[3], w, x, y, z, 19, null);
                        formRailcraft(w, x, y, z, d);
                    }));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Botania and Botanic Horizons: the lexicon's own multiblock sets
    // ---------------------------------------------------------------------------------------------------------

    /** Places the first rotation of a Botania {@code MultiblockSet}. */
    private static void placeBotaniaSet(Object set, World world, int ox, int oy, int oz, List<String> debug)
        throws Exception {
        placeBotaniaSet(set, world, ox, oy, oz, debug, false);
    }

    /** {@code halfTurn} rotates the structure by 180 degrees about the vertical axis through the origin. */
    private static void placeBotaniaSet(Object set, World world, int ox, int oy, int oz, List<String> debug,
        boolean halfTurn) throws Exception {
        int sign = halfTurn ? -1 : 1;
        Object multiblock = callMethod(set, "getForIndex", 0);
        @SuppressWarnings("unchecked")
        List<Object> components = (List<Object>) callMethod(multiblock, "getComponents");
        for (Object component : components) {
            ChunkCoordinates rel = (ChunkCoordinates) field(component, "relPos");
            Block block = (Block) field(component, "block");
            int meta = ((Integer) field(component, "meta"));
            set(world, ox + sign * rel.posX, oy + rel.posY, oz + sign * rel.posZ, block, Math.max(meta, 0));
        }
        debug.add("Botania multiblock components: " + components.size());
    }

    /** Turns the portal block into its formed, open state: the frame lies in the x-y plane. */
    private static void openElvenPortal(World world, int x, int y, int z) throws Exception {
        world.setBlockMetadataWithNotify(x, y, z, 1, FLAGS);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) setField(tile, "ticksOpen", 100);
    }

    private static void addBotania(List<OtherMultiblockDefinition> all) {
        String modMultiblocks = "vazkii.botania.common.block.ModMultiblocks";
        String[][] sets = { { "enchanter", "Mana Enchanter", "魔力附魔台", "Botania" },
            { "terrasteelPlate", "Terrestrial Agglomeration Plate", "泰拉凝聚板", "Botania" },
            { "alfPortal", "Elven Gateway", "精灵传送门", "Botania" },
            { "gaiaRitual", "Gaia Guardian Ritual", "盖亚守护者仪式", "Botania" } };
        String[] ids = { "botania/mana_enchanter", "botania/terrestrial_agglomeration_plate", "botania/alfheim_portal",
            "botania/gaia_ritual" };
        for (int i = 0; i < sets.length; i++) {
            String field = sets[i][0];
            boolean portal = "alfPortal".equals(field);
            Def def = new Def(
                ids[i],
                "Botania",
                sets[i][1],
                sets[i][2],
                modMultiblocks,
                Collections.<String>emptyList(),
                new String[] { modMultiblocks },
                (w, x, y, z, d) -> placeBotaniaSet(staticField(modMultiblocks, field), w, x, y, z, d, portal));
            if (portal) {
                def.withRunning((w, x, y, z, d) -> {
                    placeBotaniaSet(staticField(modMultiblocks, field), w, x, y, z, d, true);
                    openElvenPortal(w, x, y + 1, z);
                });
            }
            all.add(def);
        }

        String helper = "net.fuzzycraft.botanichorizons.addons.Multiblocks";
        String blocks = "net.fuzzycraft.botanichorizons.addons.BHBlocks";
        String[][] bh = { { "poolInfusion", "autoPoolInfusion", "Automated Mana Pool", "魔力喷泉" },
            { "poolAlchemy", "autoPoolAlchemy", "Automated Alchemy Pool", "炼金喷泉" },
            { "poolConjuration", "autoPoolConjuration", "Automated Conjuration Pool", "炼造喷泉" },
            { "alfPortal", "autoPortal", "Automated Elven Gateway", "人造精灵门" } };
        for (String[] entry : bh) {
            all.add(
                new Def(
                    "botanichorizons/" + entry[0],
                    "botanichorizons",
                    entry[2],
                    entry[3],
                    helper,
                    Collections.<String>emptyList(),
                    new String[] { helper },
                    (w, x, y, z, d) -> {
                        Object helperObject = staticField(helper, entry[0]);
                        Block root = (Block) staticField(blocks, entry[1]);
                        Object set = callMethod(helperObject, "lexiconMultiblock", 0, 1, -2, root, 0);
                        placeBotaniaSet(set, w, x, y, z, d);
                    }));
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Applied Energistics 2
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Standing upright in the x-y plane, one block thick. Block data 1 marks the formed, powered bridge: the tile keeps
     * its formed flags only in memory, so {@link EffectCarrierClock} restores them from this mark on every frame.
     */
    private static void placeQuantumBridge(World w, int x, int y, int z, int mark) {
        String ae = "appliedenergistics2:";
        Block ring = require(ae + "tile.BlockQuantumRing");
        Block link = require(ae + "tile.BlockQuantumLinkChamber");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) set(w, x, y + 1, z, link, mark);
                else set(w, x + dx, y + 1 + dy, z, ring, mark);
            }
        }
    }

    /**
     * The twelve edges of a 7x7x7 cube: ControllerValidator allows seven blocks between extremes, and no controller
     * on the frame touches four others in one plane. Block data above zero is the powered state.
     */
    private static void placeController(World w, int x, int y, int z, int meta) {
        Block controller = require("appliedenergistics2:tile.BlockController");
        for (int dx = 0; dx < 7; dx++) {
            for (int dy = 0; dy < 7; dy++) {
                for (int dz = 0; dz < 7; dz++) {
                    int extremes = (dx == 0 || dx == 6 ? 1 : 0) + (dy == 0 || dy == 6 ? 1 : 0)
                        + (dz == 0 || dz == 6 ? 1 : 0);
                    if (extremes >= 2) set(w, x + dx - 3, y + dy, z + dz - 3, controller, meta);
                }
            }
        }
    }

    /**
     * The largest crafting cluster: a full 17x17x17 cube (CraftingCPUCalculator allows 16 blocks between extremes). The
     * preview world holds at most 4096 tile entities, so the core of the cube is left empty; from outside the cluster
     * looks the same.
     */
    private static void placeCraftingCube(World w, int x, int y, int z, int meta) {
        String ae = "appliedenergistics2:";
        Block storage = require(ae + "tile.BlockCraftingStorage");
        Block unit = require(ae + "tile.BlockCraftingUnit");
        Block monitor = require(ae + "tile.BlockCraftingMonitor");
        for (int dx = 0; dx < 17; dx++) {
            for (int dy = 0; dy < 17; dy++) {
                for (int dz = 0; dz < 17; dz++) {
                    boolean shell = dx == 0 || dy == 0 || dz == 0 || dx == 16 || dy == 16 || dz == 16;
                    boolean core = dx >= 3 && dx <= 13 && dy >= 3 && dy <= 13 && dz >= 3 && dz <= 13;
                    if (core) continue;
                    set(w, x + dx - 8, y + dy, z + dz - 8, shell ? storage : unit, meta);
                }
            }
        }
        set(w, x, y + 8, z - 8, monitor, meta);
    }

    private static void addAe2(List<OtherMultiblockDefinition> all) {
        String ae = "appliedenergistics2:";
        all.add(
            new Def(
                "ae2/quantum_bridge",
                "appliedenergistics2",
                "Quantum Network Bridge",
                "量子网络桥",
                "appeng.tile.qnb.TileQuantumBridge",
                Arrays.asList("quantum link chamber", "量子环", "量子链接仓"),
                new String[] { ae + "tile.BlockQuantumLinkChamber", ae + "tile.BlockQuantumRing" },
                (w, x, y, z, d) -> placeQuantumBridge(w, x, y, z, 0))
                    .withRunning((w, x, y, z, d) -> placeQuantumBridge(w, x, y, z, 1)));
        all.add(
            new Def(
                "ae2/crafting_cpu",
                "appliedenergistics2",
                "Crafting CPU",
                "合成处理单元",
                "appeng.tile.crafting.TileCraftingTile",
                Arrays.asList("crafting cpu", "合成CPU"),
                new String[] { ae + "tile.BlockCraftingStorage", ae + "tile.BlockCraftingUnit",
                    ae + "tile.BlockCraftingMonitor" },
                (w, x, y, z, d) -> {
                    // Smallest cluster: one storage block and the monitor beside it.
                    set(w, x, y, z, require(ae + "tile.BlockCraftingStorage"), 0);
                    set(w, x, y, z - 1, require(ae + "tile.BlockCraftingMonitor"), 0);
                }).withRunning((w, x, y, z, d) -> {
                    // Block data bit 8 is the formed flag and bit 4 the powered flag of a crafting block.
                    set(w, x, y, z, require(ae + "tile.BlockCraftingStorage"), 12);
                    set(w, x, y, z - 1, require(ae + "tile.BlockCraftingMonitor"), 12);
                })
                    .withRunningLargest((w, x, y, z, d) -> placeCraftingCube(w, x, y, z, 12))
                    .withLargest((w, x, y, z, d) -> placeCraftingCube(w, x, y, z, 0)));
        all.add(
            new Def(
                "ae2/controller",
                "appliedenergistics2",
                "ME Controller",
                "ME控制器",
                "appeng.tile.networking.TileController",
                Arrays.asList("controller", "ME控制器"),
                new String[] { ae + "tile.BlockController" },
                (w, x, y, z, d) -> set(w, x, y, z, require(ae + "tile.BlockController"), 0))
                    .withRunning((w, x, y, z, d) -> set(w, x, y, z, require(ae + "tile.BlockController"), 1))
                    .withRunningLargest((w, x, y, z, d) -> placeController(w, x, y, z, 1))
                    .withLargest((w, x, y, z, d) -> placeController(w, x, y, z, 0)));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Other mods
    // ---------------------------------------------------------------------------------------------------------

    private static void addMisc(List<OtherMultiblockDefinition> all) {
        // Tinkers' Construct smeltery: bricks floor, a ring of bricks three high, the controller in the front wall.
        all.add(
            new Def(
                "tconstruct/smeltery",
                "TConstruct",
                "Smeltery",
                "冶炼炉",
                "tconstruct.smeltery.logic.SmelteryLogic",
                Arrays.asList("smeltery"),
                new String[] { "TConstruct:Smeltery" },
                (w, x, y, z, d) -> placeSmeltery(w, x, y, z, d, 1))
                    .withLargest((w, x, y, z, d) -> placeSmeltery(w, x, y, z, d, 4)));

        // A smeltery for the body text of the page: the usual 5x5 base with every part the page names.
        all.add(
            new Def(
                "tconstruct/smeltery_showcase",
                "TConstruct",
                "Smeltery with casting equipment",
                "冶炼炉（含浇铸设施）",
                "tconstruct.smeltery.logic.SmelteryLogic",
                Arrays.asList("smeltery", "冶炼炉", "smeltery casting"),
                new String[] { "TConstruct:Smeltery" },
                (w, x, y, z, d) -> placeSmeltery(w, x, y, z, d, 2, 4, true)));

        // AE2 spatial tower (schematic): four columns of spatial pylons at the corners of a rectangle, and one spatial
        // IO port. The columns' outermost blocks span the cuboid, and the space inside it, one block in, is exchanged.
        all.add(
            new Def(
                "ae2/spatial_tower",
                "appliedenergistics2",
                "Spatial Pylon",
                "空间塔",
                "appeng.tile.spatial.TileSpatialPylon",
                Arrays.asList("spatial pylon", "spatial tower", "空间塔"),
                new String[] { "appliedenergistics2:tile.BlockSpatialPylon",
                    "appliedenergistics2:tile.BlockSpatialIOPort" },
                (w, x, y, z, d) -> {
                    Block pylon = require("appliedenergistics2:tile.BlockSpatialPylon");
                    for (int cx = 0; cx <= 4; cx += 4) {
                        for (int cz = 0; cz <= 4; cz += 4) {
                            for (int dy = 0; dy < 4; dy++) {
                                set(w, x + cx - 2, y + dy, z + cz - 2, pylon, 0);
                            }
                        }
                    }
                    // The port stands in front of the columns, its front face towards the viewer (south).
                    set(w, x, y, z + 3, require("appliedenergistics2:tile.BlockSpatialIOPort"), 0);
                    TileEntity port = w.getTileEntity(x, y, z + 3);
                    if (port != null) {
                        try {
                            callMethod(port, "setOrientation", ForgeDirection.SOUTH, ForgeDirection.UP);
                        } catch (Exception failure) {
                            WikiShot.LOG.warn("Spatial IO port orientation not set: {}", failure.toString());
                        }
                    }
                }));

        // Forestry multifarm (schematic): a 5x4x5 body of farm blocks with a gearbox, a hatch, a valve and a control,
        // and a field of crops on each side with a channel of water between the body and the crops.
        all.add(
            new Def(
                "forestry/multifarm",
                "Forestry",
                "Multifarm",
                "多功能农场",
                "forestry.farming.multiblock.FarmController",
                Arrays.asList("multifarm", "multi farm", "多功能农场"),
                new String[] { "Forestry:ffarm" },
                (w, x, y, z, d) -> {
                    Block farm = require("Forestry:ffarm");
                    // The ground under everything.
                    for (int dx = -9; dx <= 9; dx++) {
                        for (int dz = -9; dz <= 9; dz++) {
                            set(w, x + dx, y - 1, z + dz, Blocks.dirt, 0);
                        }
                    }
                    // Four fields of wheat, one on each side of the body.
                    for (int side = 0; side < 4; side++) {
                        for (int along = -3; along <= 3; along++) {
                            for (int out = 4; out <= 8; out++) {
                                int dx = side % 2 == 0 ? along : (side == 1 ? out : -out);
                                int dz = side % 2 == 0 ? (side == 0 ? out : -out) : along;
                                if (out == 4) {
                                    set(w, x + dx, y - 1, z + dz, Blocks.water, 0);
                                } else {
                                    set(w, x + dx, y - 1, z + dz, Blocks.farmland, 7);
                                    set(w, x + dx, y, z + dz, Blocks.wheat, 7);
                                }
                            }
                        }
                    }
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            for (int dy = 0; dy < 4; dy++) {
                                set(w, x + dx, y + dy, z + dz, farm, 0);
                            }
                        }
                    }
                    set(w, x - 2, y + 1, z + 2, farm, 2);
                    set(w, x, y + 1, z + 2, farm, 3);
                    set(w, x + 2, y + 1, z + 2, farm, 4);
                    set(w, x, y + 3, z, farm, 5);
                }));

        // Forestry alveary: a 3x3x3 block of alveary blocks under a layer of wooden slabs.
        all.add(
            new Def(
                "forestry/alveary",
                "Forestry",
                "Alveary",
                "蜂箱组",
                "forestry.apiculture.tiles.TileAlveary",
                Arrays.asList("alveary"),
                new String[] { "Forestry:alveary" },
                (w, x, y, z, d) -> {
                    Block alveary = require("Forestry:alveary");
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            for (int dy = 0; dy < 3; dy++) {
                                set(w, x + dx, y + dy, z + dz, alveary, 0);
                            }
                            set(w, x + dx, y + 3, z + dz, Blocks.wooden_slab, 0);
                        }
                    }
                    // The centre must stay a plain block. Block data: 1 entrance, 2 swarmer, 3 fan, 4 heater,
                    // 5 hygroregulator, 6 stabiliser, 7 sieve. The entrance faces the viewer (south).
                    set(w, x, y, z + 1, alveary, 1);
                    set(w, x, y + 2, z, alveary, 2);
                    set(w, x - 1, y + 1, z, alveary, 3);
                    set(w, x + 1, y + 1, z, alveary, 4);
                    set(w, x - 1, y, z - 1, alveary, 5);
                    set(w, x + 1, y, z - 1, alveary, 6);
                    set(w, x, y, z - 1, alveary, 7);
                }));

        // Draconic Evolution reactor: four stabilizers on the horizontal axes and an energy injector above and below,
        // all facing the core. The core is generated by the mod, so only the powered-on picture shows it.
        all.add(
            new Def(
                "draconicevolution/reactor",
                "DraconicEvolution",
                "Draconic Reactor",
                "神龙反应堆",
                "com.brandon3055.draconicevolution.common.tileentities.multiblocktiles.reactor.TileReactorCore",
                Arrays.asList("draconic reactor", "龙堆"),
                new String[] { "DraconicEvolution:reactorCore", "DraconicEvolution:reactorStabilizer" },
                (w, x, y, z, d) -> placeReactor(w, x, y, z, false))
                    .withRunning((w, x, y, z, d) -> placeReactor(w, x, y, z, true)));

        // Blood Magic arcane plinth with the first two rings of pedestals.
        all.add(
            new Def(
                "bloodmagic/arcane_plinth",
                "AWWayofTime",
                "Arcane Plinth",
                "奥术基柱",
                "WayofTime.alchemicalWizardry.common.tileEntity.TEPlinth",
                Arrays.asList("plinth", "pedestal"),
                new String[] { "AWWayofTime:blockPlinth", "AWWayofTime:blockPedestal" },
                (w, x, y, z, d) -> {
                    Block plinth = require("AWWayofTime:blockPlinth");
                    Block pedestal = require("AWWayofTime:blockPedestal");
                    set(w, x, y, z, plinth, 0);
                    int[][] first = { { 1, 2 }, { -1, 2 }, { 1, -2 }, { -1, -2 }, { 2, 0 }, { -2, 0 } };
                    int[][] second = { { 3, 5 }, { -3, 5 }, { 3, -5 }, { -3, -5 }, { 6, 0 }, { -6, 0 } };
                    for (int[] p : first) set(w, x + p[0], y, z + p[1], pedestal, 0);
                    for (int[] p : second) set(w, x + p[0], y + 1, z + p[1], pedestal, 0);
                }));

        // Witchery altar: six altar blocks in a 2x3 rectangle.
        all.add(
            new Def(
                "witchery/altar",
                "witchery",
                "Altar",
                "祭坛",
                "com.emoniph.witchery.blocks.BlockAltar",
                Arrays.asList("altar"),
                new String[] { "witchery:altar" },
                (w, x, y, z, d) -> {
                    Block altar = require("witchery:altar");
                    for (int dx = 0; dx < 2; dx++) {
                        for (int dz = 0; dz < 3; dz++) {
                            set(w, x + dx, y, z + dz, altar, 0);
                        }
                    }
                }));

        // IndustrialCraft 2 nuclear reactor with a reactor chamber on each side.
        all.add(
            new Def(
                "ic2/nuclear_reactor",
                "IC2",
                "Nuclear Reactor",
                "核反应堆",
                "ic2.core.block.reactor.tileentity.TileEntityNuclearReactorElectric",
                Arrays.asList("nuclear reactor", "reactor chamber"),
                new String[] { "IC2:blockGenerator", "IC2:blockReactorChamber" },
                (w, x, y, z, d) -> {
                    // The reactor with a chamber on each of its six sides, the most a reactor can have.
                    Block generator = require("IC2:blockGenerator");
                    Block chamber = require("IC2:blockReactorChamber");
                    set(w, x, y, z, generator, 5);
                    for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                        set(w, x + side.offsetX, y + side.offsetY, z + side.offsetZ, chamber, 0);
                    }
                }));

        // Blood Magic armour forge: the forge stone in the middle and filled blood sockets laid out as the piece of
        // armour (offsets from ArmourForge.initializeRecipes, direction 1: socket at x + xOff, z - zOff).
        int[][][] armour = { { { -1, 1 }, { 0, 1 }, { 1, 1 }, { -1, 0 }, { 1, 0 } },
            { { -1, 0 }, { 1, 0 }, { -1, -1 }, { 0, -1 }, { 1, -1 }, { -1, -2 }, { 0, -2 }, { 1, -2 } },
            { { -1, 1 }, { 0, 1 }, { 1, 1 }, { -1, 0 }, { 1, 0 }, { -1, -1 }, { 1, -1 } },
            { { -1, 1 }, { 1, 1 }, { -1, 0 }, { 1, 0 } } };
        String[] armourId = { "helmet", "chestplate", "leggings", "boots" };
        String[] armourLabel = { "头盔", "胸甲", "护腿", "靴子" };
        Builder[] armourBuilders = new Builder[4];
        for (int i = 0; i < 4; i++) {
            final int[][] offsets = armour[i];
            armourBuilders[i] = (w, x, y, z, d) -> {
                set(w, x, y, z, require("AWWayofTime:armourForge"), 0);
                Block socket = require("AWWayofTime:bloodSocket");
                for (int[] o : offsets) {
                    set(w, x + o[0], y, z - o[1], socket, 0);
                }
            };
        }
        all.add(
            new Def(
                "bloodmagic/armour_forge",
                "AWWayofTime",
                "Soul Armour Forge",
                "灵魂装甲锻造石",
                "WayofTime.alchemicalWizardry.common.block.ArmourForge",
                Arrays.asList("armour forge", "soul armour forge", "灵魂装甲锻造石"),
                new String[] { "AWWayofTime:armourForge", "AWWayofTime:bloodSocket" },
                armourBuilders[0]).withChoices("piece", armourId, armourLabel, armourBuilders));
    }

    /**
     * Smeltery with a square interior of {@code half * 2 - 1} blocks (SmelteryLogic accepts up to seven), three layers
     * high, a brick floor and the controller in the front wall.
     */
    private static void placeSmeltery(World w, int x, int y, int z, List<String> d, int half) {
        placeSmeltery(w, x, y, z, d, half, 3, false);
    }

    /**
     * A smeltery whose outer wall is {@code 2 * half + 1} blocks wide and {@code layers} high on a floor. The
     * controller
     * is in the south wall, facing the viewer, a lava tank is in the west wall and a drain in the east wall, as the
     * smeltery's own check needs at least a controller and a lava tank on its first level. With {@code showcase} the
     * wall gets more tanks, and a faucet over a casting table and a casting basin stand outside the drain.
     */
    private static void placeSmeltery(World w, int x, int y, int z, List<String> d, int half, int layers,
        boolean showcase) {
        Block smeltery = require("TConstruct:Smeltery");
        Block tank = require("TConstruct:LavaTank");
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                set(w, x + dx, y - 1, z + dz, smeltery, 2);
                if (Math.abs(dx) != half && Math.abs(dz) != half) continue;
                for (int dy = 0; dy < layers; dy++) {
                    set(w, x + dx, y + dy, z + dz, smeltery, 2);
                }
            }
        }
        // The viewer sees the south and east faces. A one-wide smeltery has only one non-corner block per wall, so
        // the controller takes the south wall, the lava tank the east wall and the drain the west wall; wider ones put
        // the tanks beside the controller and the drain in the east wall.
        set(w, x, y, z + half, smeltery, 0);
        setFacing(w, x, y, z + half, 3, d);
        if (half == 1) {
            placeTank(w, x + half, y, z, tank);
            set(w, x - half, y, z, smeltery, 1);
            setFacing(w, x - half, y, z, 4, d);
        } else {
            placeTank(w, x - 1, y, z + half, tank);
            placeTank(w, x + 1, y, z + half, tank);
            set(w, x + half, y, z, smeltery, 1);
            setFacing(w, x + half, y, z, 5, d);
            if (showcase) {
                placeTank(w, x - 1, y + 1, z + half, tank);
                placeTank(w, x + 1, y + 1, z + half, tank);
            }
        }
        if (showcase) {
            Block seared = require("TConstruct:SearedBlock");
            // Faucet on the drain, with a casting table under it and casting basins beside it.
            set(w, x + half + 1, y, z, seared, 1);
            setFacing(w, x + half + 1, y, z, 5, d);
            set(w, x + half + 1, y - 1, z, seared, 0);
            set(w, x + half + 1, y - 1, z + 2, seared, 2);
            set(w, x + half + 1, y - 1, z - 2, seared, 2);
        }
    }

    /** Places a lava tank and fills it with lava, which is what a smeltery tank holds as fuel. */
    private static void placeTank(World w, int x, int y, int z, Block tank) {
        set(w, x, y, z, tank, 0);
        TileEntity tile = w.getTileEntity(x, y, z);
        if (tile instanceof IFluidHandler) {
            ((IFluidHandler) tile).fill(ForgeDirection.UNKNOWN, new FluidStack(FluidRegistry.LAVA, 4000), true);
        }
    }

    /** Writes the facing a block's tile keeps in a field called {@code direction}: 2 north, 3 south, 4 west, 5 east. */
    private static void setFacing(World w, int x, int y, int z, int side, List<String> d) {
        TileEntity tile = w.getTileEntity(x, y, z);
        if (tile == null) return;
        try {
            setField(tile, "direction", (byte) side);
        } catch (Exception failure) {
            d.add("Facing not set at " + x + "," + y + "," + z + ": " + failure);
        }
    }

    /** The Draconic Evolution reactor parts; with {@code core} the fuelled, charged core is added as well. */
    private static void placeReactor(World w, int x, int y, int z, boolean core) throws Exception {
        Block stabilizer = require("DraconicEvolution:reactorStabilizer");
        Block injector = require("DraconicEvolution:reactorEnergyInjector");
        int[][] horizontal = { { 3, 0 }, { -3, 0 }, { 0, 3 }, { 0, -3 } };
        for (int[] offset : horizontal) {
            set(w, x + offset[0], y, z + offset[1], stabilizer, 0);
            TileEntity tile = w.getTileEntity(x + offset[0], y, z + offset[1]);
            setField(tile, "facing", ForgeDirection.getOrientation(facingTowards(offset[0], 0, offset[1])));
        }
        int[] vertical = { 3, -3 };
        for (int offset : vertical) {
            set(w, x, y + offset, z, injector, 0);
            TileEntity tile = w.getTileEntity(x, y + offset, z);
            setField(tile, "facing", offset > 0 ? ForgeDirection.DOWN : ForgeDirection.UP);
        }
        if (core) {
            set(w, x, y, z, require("DraconicEvolution:reactorCore"), 0);
            TileEntity tile = w.getTileEntity(x, y, z);
            // A full fuel chamber, a charged shield and a hot reaction make the core large.
            setField(tile, "reactorFuel", 60000);
            setField(tile, "maxFieldCharge", 1_000_000D);
            setField(tile, "fieldCharge", 700_000D);
            setField(tile, "reactionTemperature", 9000D);
            // Connects the stabilizers and injectors to the core, as placing the core does in the game.
            callMethod(tile, "updateReactorParts", true);
        }
    }

    /** The {@link ForgeDirection} ordinal pointing from an offset back to the origin. */
    private static int facingTowards(int dx, int dy, int dz) {
        if (dx > 0) return ForgeDirection.WEST.ordinal();
        if (dx < 0) return ForgeDirection.EAST.ordinal();
        if (dz > 0) return ForgeDirection.NORTH.ordinal();
        if (dz < 0) return ForgeDirection.SOUTH.ordinal();
        return dy > 0 ? ForgeDirection.DOWN.ordinal() : ForgeDirection.UP.ordinal();
    }
}
