package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.Loader;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.selection.BlockPosition;

/**
 * Thaumcraft 4, Automagy, Thaumic Horizons and Thaumic Bases multiblock definitions derived directly from each mod's
 * structure validation and wand-trigger conversion code.
 */
final class ThaumcraftMultiblockDefinitions {

    static final String PARAM_STATE = "state";
    static final String PARAM_LAYOUT = "layout";
    static final String STATE_ACTIVATED = "activated";
    static final String STATE_UNACTIVATED = "unactivated";
    static final String STATE_ACTIVATED_LIT = "activated_lit";
    static final String STATE_ACTIVATED_IDLE = "activated_idle";
    static final String LAYOUT_CLASSIC_QUICKSILVER = "classic_quicksilver";
    static final String LAYOUT_CORE_ACTIVATED = "core_activated";
    static final String LAYOUT_CORE_WITH_PEDESTALS = "core_with_pedestals";
    static final String LAYOUT_CORE_UNFORMED = "core_unformed";
    static final String FURNACE_WITH_5_ALEMBICS = "with_alembics_5";
    static final String FURNACE_WITH_1_ALEMBIC = "with_alembics_1";
    static final String FURNACE_LIT = "furnace_lit";
    static final String FURNACE_IDLE = "furnace_idle";
    static final String ALEMBIC_SINGLE = "single";
    static final String ALEMBIC_STACK_5 = "stack_5";

    private static final String PREVIEW_NODE_ID = "wikishot:preview_node";

    private ThaumcraftMultiblockDefinitions() {}

    static List<OtherMultiblockDefinition> createAll() {
        return Collections.unmodifiableList(
            Arrays.<OtherMultiblockDefinition>asList(
                new NodeInAJarDefinition(),
                new AdvancedNodeInAJarDefinition(),
                new AlchemicalFurnaceDefinition(),
                new ArcaneAlembicDefinition(),
                new ThaumiumAlchemicalFurnaceDefinition(),
                new AdvancedAlchemicalFurnaceDefinition(),
                new InfernalFurnaceDefinition(),
                new ThaumatoriumDefinition(),
                new CurativeVatDefinition(),
                new InfusionAltarDefinition()));
    }

    private static SubjectParameter stateParameter(String defaultValue, boolean activatedFirst) {
        SubjectParameterOption activated = new SubjectParameterOption(
            STATE_ACTIVATED,
            I18n.format("gui.wikishot.other_multiblock.state.activated"));
        SubjectParameterOption unactivated = new SubjectParameterOption(
            STATE_UNACTIVATED,
            I18n.format("gui.wikishot.other_multiblock.state.unactivated"));
        List<SubjectParameterOption> options = activatedFirst ? Arrays.asList(activated, unactivated)
            : Arrays.asList(unactivated, activated);
        return SubjectParameter.enumeration(
            PARAM_STATE,
            I18n.format("gui.wikishot.other_multiblock.parameter.state"),
            I18n.format("gui.wikishot.other_multiblock.parameter.state.tooltip"),
            options,
            defaultValue);
    }

    private static SubjectParameter nodeJarStateParameter() {
        List<SubjectParameterOption> options = Arrays.asList(
            new SubjectParameterOption(
                STATE_UNACTIVATED,
                I18n.format("gui.wikishot.other_multiblock.state.node_jar_unactivated")),
            new SubjectParameterOption(
                STATE_ACTIVATED,
                I18n.format("gui.wikishot.other_multiblock.state.node_jar_activated")));
        return SubjectParameter.enumeration(
            PARAM_STATE,
            I18n.format("gui.wikishot.other_multiblock.parameter.state"),
            I18n.format("gui.wikishot.other_multiblock.parameter.state.tooltip"),
            options,
            STATE_UNACTIVATED);
    }

    private static final class NodeInAJarDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/node_in_a_jar";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Node in a Jar";
        }

        @Override
        public String chineseName() {
            return "缸中节点";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.items.wands.WandManager#fitNodeJar";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("tc4", "thaumcraft", "nodejar", "node in a jar", "缸中节点", "节点装罐");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "multiblock", "structure", "node");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(nodeJarStateParameter());
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_UNACTIVATED);
            if (STATE_ACTIVATED.equals(state)) {
                placeJarNode(tc, world, origin.x, origin.y, origin.z);
                debugLines.add("State: activated (TileJarNode)");
                return;
            }
            int ox = origin.x;
            int oy = origin.y + 1;
            int oz = origin.z;
            // WandManager.fitNodeJar: layer 0 (oy+2) = slabWood, layers 1..3 (oy+1, oy, oy-1) = glass, center = INode.
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 3; dz++) {
                    world.setBlock(ox + dx, oy + 2, oz + dz, Blocks.wooden_slab, 0, 3);
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 1 && dy == 0 && dz == 1) {
                            placeAuraNode(tc, world, ox + 1, oy, oz + 1);
                        } else {
                            world.setBlock(ox + dx, oy + dy, oz + dz, Blocks.glass, 0, 3);
                        }
                    }
                }
            }
            boolean fits = tc.invokeFit("fitNodeJar", world, ox, oy, oz);
            debugLines.add("State: unactivated (3x3x4, fitNodeJar=" + fits + ")");
        }

        @Override
        public void cleanupAfterFreeze() {
            Access.cleanupPreviewNodeLocation();
        }
    }

    private static final class AdvancedNodeInAJarDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "automagy/advanced_node_in_a_jar";
        }

        @Override
        public String modId() {
            return "Automagy";
        }

        @Override
        public String englishName() {
            return "Advanced Node in a Jar";
        }

        @Override
        public String chineseName() {
            return "高级缸中节点";
        }

        @Override
        public String implementationClass() {
            return "tuhljin.automagy.lib.events.WandEventManager#isAdvJarStructureAt";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays
                .asList("automagy", "tc4", "thaumcraft", "advnodejar", "advanced node in a jar", "高级缸中节点", "无损装罐");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("automagy", "thaumcraft", "multiblock", "structure", "node");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null && Loader.isModLoaded("Automagy");
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(nodeJarStateParameter());
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_UNACTIVATED);
            if (STATE_ACTIVATED.equals(state)) {
                placeJarNode(tc, world, origin.x, origin.y, origin.z);
                debugLines.add("State: activated (TileJarNode)");
                return;
            }
            int ox = origin.x;
            int oy = origin.y + 1;
            int oz = origin.z;
            // Automagy WandEventManager.isAdvJarStructureAt:
            // layer 0 (oy+2) = warded Silverwood Log (blockWarded + TileWarded{blockMagicalLog, md=1}),
            // layers 1..3 (oy+1, oy, oy-1) = Warded Glass (blockCosmeticOpaque meta 2), center = INode.
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 3; dz++) {
                    placeWardedSilverwoodLog(tc, world, ox + dx, oy + 2, oz + dz);
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 1 && dy == 0 && dz == 1) {
                            placeAuraNode(tc, world, ox + 1, oy, oz + 1);
                        } else {
                            world.setBlock(ox + dx, oy + dy, oz + dz, tc.blockCosmeticOpaque, 2, 3);
                        }
                    }
                }
            }
            debugLines.add("State: unactivated (3x3x4, warded silverwood + warded glass + TileNode)");
        }

        @Override
        public void cleanupAfterFreeze() {
            Access.cleanupPreviewNodeLocation();
        }
    }

    private static final class AdvancedAlchemicalFurnaceDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/advanced_alchemical_furnace";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Advanced Alchemical Furnace";
        }

        @Override
        public String chineseName() {
            return "荒古炼金炉";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileAlchemyFurnaceAdvanced";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays
                .asList("tc4", "thaumcraft", "advalchemyfurnace", "advanced alchemical furnace", "荒古炼金炉", "高级炼金炉");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "multiblock", "structure", "alchemy");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            List<SubjectParameterOption> options = Arrays.asList(
                new SubjectParameterOption(
                    STATE_ACTIVATED_LIT,
                    I18n.format("gui.wikishot.other_multiblock.state.activated_lit")),
                new SubjectParameterOption(
                    STATE_ACTIVATED_IDLE,
                    I18n.format("gui.wikishot.other_multiblock.state.activated_idle")),
                new SubjectParameterOption(
                    STATE_UNACTIVATED,
                    I18n.format("gui.wikishot.other_multiblock.state.unactivated")));
            return Collections.singletonList(
                SubjectParameter.enumeration(
                    PARAM_STATE,
                    I18n.format("gui.wikishot.other_multiblock.parameter.state"),
                    I18n.format("gui.wikishot.other_multiblock.parameter.state.tooltip"),
                    options,
                    STATE_ACTIVATED_LIT));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_ACTIVATED_LIT);
            int cx = origin.x + 1;
            int cy = origin.y;
            int cz = origin.z + 1;
            if (STATE_UNACTIVATED.equals(state)) {
                // WandManager.createAdvancedAlchemicalFurnace pre-wand matrix:
                // dy=0: center = blockStoneDevice:0 (Alchemical Furnace), 8 surrounding = blockMetalDevice:3
                // dy=1: cardinal = blockMetalDevice:9 (Alchemical Construct), corners = blockMetalDevice:1 (Alembic)
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) {
                            world.setBlock(cx, cy, cz, tc.blockStoneDevice, 0, 3);
                        } else {
                            world.setBlock(cx + dx, cy, cz + dz, tc.blockMetalDevice, 3, 3);
                            int upperMeta = (dx == 0 || dz == 0) ? 9 : 1;
                            world.setBlock(cx + dx, cy + 1, cz + dz, tc.blockMetalDevice, upperMeta, 3);
                        }
                    }
                }
                debugLines.add("State: unactivated (3x2x3 blueprint)");
                return;
            }
            // Exact post-wand block placement from WandManager.createAdvancedAlchemicalFurnace.
            world.setBlock(cx, cy, cz, tc.blockAlchemyFurnace, 0, 3);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    boolean cardinal = dx == 0 || dz == 0;
                    world.setBlock(cx + dx, cy, cz + dz, tc.blockAlchemyFurnace, cardinal ? 1 : 4, 3);
                    world.setBlock(cx + dx, cy + 1, cz + dz, tc.blockAlchemyFurnace, cardinal ? 3 : 2, 3);
                }
            }
            TileEntity center = world.getTileEntity(cx, cy, cz);
            boolean lit = STATE_ACTIVATED_LIT.equals(state);
            if (center != null && lit) {
                tc.setIntField(center, "heat", 200);
                tc.setIntField(center, "vis", 60);
            }
            debugLines.add("State: " + state + " (blockAlchemyFurnace 3x2x3)");
        }
    }

    private static final class InfernalFurnaceDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/infernal_furnace";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Infernal Furnace";
        }

        @Override
        public String chineseName() {
            return "炼狱高炉";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileArcaneFurnace";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("tc4", "thaumcraft", "infernal furnace", "arcane furnace", "炼狱高炉", "狱火熔炉");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "multiblock", "structure", "furnace");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(stateParameter(STATE_ACTIVATED, true));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_ACTIVATED);
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;
            // WandManager.fitArcaneFurnace exact 3x3x3 layout (Iron Bars facing SOUTH at (ox+1, oy+1, oz+2)).
            for (int dy = 0; dy < 3; dy++) {
                for (int dx = 0; dx < 3; dx++) {
                    for (int dz = 0; dz < 3; dz++) {
                        Block block;
                        boolean corner = (dx == 0 || dx == 2) && (dz == 0 || dz == 2);
                        if (corner) {
                            block = Blocks.nether_brick;
                        } else if (dy == 2 && dx == 1 && dz == 1) {
                            block = Blocks.air;
                        } else if (dy == 1 && dx == 1 && dz == 1) {
                            block = Blocks.lava;
                        } else if (dy == 1 && dx == 1 && dz == 2) {
                            block = Blocks.iron_bars;
                        } else {
                            block = Blocks.obsidian;
                        }
                        if (block != Blocks.air) {
                            world.setBlock(ox + dx, oy + dy, oz + dz, block, 0, 3);
                        }
                    }
                }
            }
            boolean fits = tc.invokeFit("fitArcaneFurnace", world, ox, oy, oz);
            if (STATE_ACTIVATED.equals(state)) {
                tc.invokeReplace("replaceArcaneFurnace", world, ox, oy, oz);
                debugLines.add("State: activated via WandManager.replaceArcaneFurnace (fit=" + fits + ")");
            } else {
                debugLines.add("State: unactivated (3x3x3 blueprint, fit=" + fits + ")");
            }
        }
    }

    private static final class ThaumatoriumDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/thaumatorium";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Thaumatorium";
        }

        @Override
        public String chineseName() {
            return "神秘炼金塔";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileThaumatorium";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("tc4", "thaumcraft", "thaumatorium", "神秘炼金塔", "自动炼金");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "multiblock", "structure", "alchemy");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(stateParameter(STATE_ACTIVATED, true));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_ACTIVATED);
            int x = origin.x;
            int y = origin.y;
            int z = origin.z;
            // Crucible stays at bottom in both states (WandManager.createThaumatorium).
            world.setBlock(x, y, z, tc.blockMetalDevice, 0, 3);
            if (STATE_UNACTIVATED.equals(state)) {
                world.setBlock(x, y + 1, z, tc.blockMetalDevice, 9, 3);
                world.setBlock(x, y + 2, z, tc.blockMetalDevice, 9, 3);
                debugLines.add("State: unactivated (Crucible + 2 Alchemical Constructs)");
                return;
            }
            world.setBlock(x, y + 1, z, tc.blockMetalDevice, 10, 3);
            world.setBlock(x, y + 2, z, tc.blockMetalDevice, 11, 3);
            TileEntity tile = world.getTileEntity(x, y + 1, z);
            if (tile != null) {
                tc.setObjectField(tile, "facing", ForgeDirection.SOUTH);
            }
            debugLines.add("State: activated (TileThaumatorium facing=SOUTH + TileThaumatoriumTop + Crucible)");
        }
    }

    private static final class CurativeVatDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumichorizons/curative_vat";
        }

        @Override
        public String modId() {
            return "ThaumicHorizons";
        }

        @Override
        public String englishName() {
            return "Curative Vat";
        }

        @Override
        public String chineseName() {
            return "治愈之缸";
        }

        @Override
        public String implementationClass() {
            return "com.kentington.thaumichorizons.common.tiles.TileVat";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("thaumichorizons", "tc4", "vat", "curative vat", "healing vat", "治愈之缸");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumichorizons", "thaumcraft", "multiblock", "structure");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null && Access.thaumicHorizons() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(stateParameter(STATE_ACTIVATED, true));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            HorizonsAccess th = Access.requireThaumicHorizons();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_ACTIVATED);
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;
            // WandManagerTH.fitVat exact 3x4x3 blueprint:
            // dy=0,3: 8 Greatwood Planks (blockWoodenDevice:6) + center Alchemical Construct (blockMetalDevice:9)
            // dy=1,2: 8 Glass + center Water
            for (int dy = 0; dy < 4; dy++) {
                boolean cap = dy == 0 || dy == 3;
                for (int dx = 0; dx < 3; dx++) {
                    for (int dz = 0; dz < 3; dz++) {
                        boolean center = dx == 1 && dz == 1;
                        if (cap) {
                            if (center) {
                                world.setBlock(ox + dx, oy + dy, oz + dz, tc.blockMetalDevice, 9, 3);
                            } else {
                                world.setBlock(ox + dx, oy + dy, oz + dz, tc.blockWoodenDevice, 6, 3);
                            }
                        } else {
                            world.setBlock(ox + dx, oy + dy, oz + dz, center ? Blocks.water : Blocks.glass, 0, 3);
                        }
                    }
                }
            }
            boolean fits = th.fitVat(world, ox, oy, oz);
            if (STATE_ACTIVATED.equals(state)) {
                th.replaceVat(world, ox, oy, oz);
                debugLines.add("State: activated via WandManagerTH.replaceVat (fit=" + fits + ")");
            } else {
                debugLines.add("State: unactivated (3x4x3 blueprint, fit=" + fits + ")");
            }
        }
    }

    private static final class InfusionAltarDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/infusion_altar";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Infusion Altar";
        }

        @Override
        public String chineseName() {
            return "注魔祭坛";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileInfusionMatrix";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays
                .asList("tc4", "thaumcraft", "infusion", "infusion altar", "runic matrix", "注魔祭坛", "符文矩阵", "水银块");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "multiblock", "structure", "infusion");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            // The default is the bare core: the 3x3x3 altar every player builds. The decorated layouts are options.
            List<SubjectParameterOption> options = Arrays.asList(
                new SubjectParameterOption(
                    LAYOUT_CORE_ACTIVATED,
                    I18n.format("gui.wikishot.other_multiblock.layout.core_activated")),
                new SubjectParameterOption(
                    LAYOUT_CORE_UNFORMED,
                    I18n.format("gui.wikishot.other_multiblock.layout.core_unformed")),
                new SubjectParameterOption(
                    LAYOUT_CORE_WITH_PEDESTALS,
                    I18n.format("gui.wikishot.other_multiblock.layout.core_with_pedestals")),
                new SubjectParameterOption(
                    LAYOUT_CLASSIC_QUICKSILVER,
                    I18n.format("gui.wikishot.other_multiblock.layout.classic_quicksilver")));
            return Collections.singletonList(
                SubjectParameter.enumeration(
                    PARAM_LAYOUT,
                    I18n.format("gui.wikishot.other_multiblock.parameter.layout"),
                    I18n.format("gui.wikishot.other_multiblock.parameter.layout.tooltip"),
                    options,
                    LAYOUT_CORE_ACTIVATED));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String layout = parameters.getOrDefault(PARAM_LAYOUT, LAYOUT_CORE_ACTIVATED);
            int ox = origin.x;
            int oy = origin.y + 1;
            int oz = origin.z;
            int cx = ox + 1;
            int cy = oy;
            int cz = oz + 1;

            // Core 3x3x3 pre-wand layout verified against WandManager.fitInfusionAltar:
            // bottom corners (oy) = Arcane Stone Brick (blockCosmeticSolid:7)
            // middle corners (oy+1) = Arcane Stone (blockCosmeticSolid:6)
            // bottom center (cx, cy, cz) = Arcane Pedestal (blockStoneDevice:1)
            // top center (cx, cy+2, cz) = Runic Matrix (blockStoneDevice:2)
            int[] cornerOffsets = { 0, 2 };
            for (int dx : cornerOffsets) {
                for (int dz : cornerOffsets) {
                    world.setBlock(ox + dx, oy, oz + dz, tc.blockCosmeticSolid, 7, 3);
                    world.setBlock(ox + dx, oy + 1, oz + dz, tc.blockCosmeticSolid, 6, 3);
                }
            }
            world.setBlock(cx, cy, cz, tc.blockStoneDevice, 1, 3);
            world.setBlock(cx, cy + 2, cz, tc.blockStoneDevice, 2, 3);

            if (LAYOUT_CORE_UNFORMED.equals(layout)) {
                // The blocks as a player places them, before the wand turns them into an altar.
                debugLines.add("Layout: core before the wand is used");
                return;
            }
            boolean fits = tc.invokeFit("fitInfusionAltar", world, ox, oy, oz);
            tc.invokeReplace("replaceInfusionAltar", world, ox, oy, oz);
            if (LAYOUT_CORE_ACTIVATED.equals(layout)) {
                debugLines.add("Layout: activated core via WandManager.replaceInfusionAltar (fit=" + fits + ")");
                return;
            }

            int[][] outerPedestals = { { -3, 0 }, { 3, 0 }, { 0, -3 }, { 0, 3 }, { -2, -2 }, { -2, 2 }, { 2, -2 },
                { 2, 2 } };
            for (int[] offset : outerPedestals) {
                world.setBlock(cx + offset[0], cy, cz + offset[1], tc.blockStoneDevice, 1, 3);
            }
            if (LAYOUT_CORE_WITH_PEDESTALS.equals(layout)) {
                debugLines.add("Layout: activated core + 8 symmetric outer pedestals (fit=" + fits + ")");
                return;
            }

            // Classic GTNH stabilized altar: full 7x7 Quicksilver Block floor underneath, 8 symmetric outer pedestals,
            // 8 symmetric white Tallow Candles, and 4 corner Mixed Crystal Clusters.
            Block floorBlock = Access.quicksilverBlock();
            int floorMeta = floorBlock != null ? 0 : 6;
            if (floorBlock == null) floorBlock = tc.blockCosmeticSolid;
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    world.setBlock(cx + dx, cy - 1, cz + dz, floorBlock, floorMeta, 3);
                }
            }

            int[][] candles = { { -3, -1 }, { -3, 1 }, { 3, -1 }, { 3, 1 }, { -1, -3 }, { 1, -3 }, { -1, 3 },
                { 1, 3 } };
            for (int[] offset : candles) {
                world.setBlock(cx + offset[0], cy, cz + offset[1], tc.blockCandle, 0, 3);
            }

            int[][] crystals = { { -3, -3 }, { -3, 3 }, { 3, -3 }, { 3, 3 } };
            for (int[] offset : crystals) {
                world.setBlock(cx + offset[0], cy, cz + offset[1], tc.blockCrystal, 6, 3);
            }

            debugLines.add(
                "Layout: classic 7x7 stabilized altar (floor="
                    + (Access.quicksilverBlock() != null ? "TBBlocks.quicksilverBlock" : "arcane_stone_fallback")
                    + ", fitInfusionAltar="
                    + fits
                    + ")");
        }
    }

    private static SubjectParameter alchemyFurnaceParameter() {
        List<SubjectParameterOption> options = Arrays.asList(
            new SubjectParameterOption(
                FURNACE_WITH_5_ALEMBICS,
                I18n.format("gui.wikishot.other_multiblock.furnace.with_alembics_5")),
            new SubjectParameterOption(
                FURNACE_WITH_1_ALEMBIC,
                I18n.format("gui.wikishot.other_multiblock.furnace.with_alembics_1")),
            new SubjectParameterOption(FURNACE_LIT, I18n.format("gui.wikishot.other_multiblock.furnace.lit")),
            new SubjectParameterOption(FURNACE_IDLE, I18n.format("gui.wikishot.other_multiblock.furnace.idle")));
        return SubjectParameter.enumeration(
            PARAM_STATE,
            I18n.format("gui.wikishot.other_multiblock.parameter.furnace"),
            I18n.format("gui.wikishot.other_multiblock.parameter.furnace.tooltip"),
            options,
            FURNACE_WITH_5_ALEMBICS);
    }

    private static final class AlchemicalFurnaceDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/alchemical_furnace";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Alchemical Furnace";
        }

        @Override
        public String chineseName() {
            return "炼金炉";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileAlchemyFurnace";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("tc4", "thaumcraft", "alchemical furnace", "alchemy furnace", "alembic", "炼金炉", "蒸馏塔");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "alchemy", "structure", "furnace");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(alchemyFurnaceParameter());
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String mode = parameters.getOrDefault(PARAM_STATE, FURNACE_WITH_5_ALEMBICS);
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;

            world.setBlock(ox, oy, oz, tc.blockStoneDevice, 0, 3);
            boolean lit = !FURNACE_IDLE.equals(mode);
            if (lit) {
                TileEntity furnaceTile = world.getTileEntity(ox, oy, oz);
                if (furnaceTile != null) {
                    tc.setIntField(furnaceTile, "furnaceBurnTime", 200);
                    tc.setIntField(furnaceTile, "vis", 20);
                }
            }
            int alembics = FURNACE_WITH_5_ALEMBICS.equals(mode) ? 5 : FURNACE_WITH_1_ALEMBIC.equals(mode) ? 1 : 0;
            for (int i = 1; i <= alembics; i++) {
                placeAlembic(tc, world, ox, oy + i, oz);
            }
            debugLines.add("Mode: " + mode + " (lit=" + lit + ", alembics=" + alembics + ")");
        }
    }

    private static final class ArcaneAlembicDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumcraft/arcane_alembic";
        }

        @Override
        public String modId() {
            return "Thaumcraft";
        }

        @Override
        public String englishName() {
            return "Arcane Alembic";
        }

        @Override
        public String chineseName() {
            return "奥术蒸馏器";
        }

        @Override
        public String implementationClass() {
            return "thaumcraft.common.tiles.TileAlembic";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("tc4", "thaumcraft", "alembic", "arcane alembic", "蒸馏器", "奥术蒸馏器");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "alchemy", "structure", "alembic");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            List<SubjectParameterOption> options = Arrays.asList(
                new SubjectParameterOption(ALEMBIC_SINGLE, I18n.format("gui.wikishot.other_multiblock.alembic.single")),
                new SubjectParameterOption(
                    ALEMBIC_STACK_5,
                    I18n.format("gui.wikishot.other_multiblock.alembic.stack_5")));
            return Collections.singletonList(
                SubjectParameter.enumeration(
                    PARAM_STATE,
                    I18n.format("gui.wikishot.other_multiblock.parameter.alembic"),
                    I18n.format("gui.wikishot.other_multiblock.parameter.alembic.tooltip"),
                    options,
                    ALEMBIC_SINGLE));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            String mode = parameters.getOrDefault(PARAM_STATE, ALEMBIC_SINGLE);
            int count = ALEMBIC_STACK_5.equals(mode) ? 5 : 1;
            for (int i = 0; i < count; i++) {
                placeAlembic(tc, world, origin.x, origin.y + i, origin.z);
            }
            debugLines.add("Mode: " + mode + " (count=" + count + ")");
        }
    }

    private static final class ThaumiumAlchemicalFurnaceDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "thaumicbases/thaumium_alchemical_furnace";
        }

        @Override
        public String modId() {
            return "thaumicbases";
        }

        @Override
        public String englishName() {
            return "Thaumium Alchemical Furnace";
        }

        @Override
        public String chineseName() {
            return "神秘炼金炉";
        }

        @Override
        public String implementationClass() {
            return "tb.common.tile.TileAdvAlchemicalFurnace";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList(
                "tb",
                "thaumicbases",
                "thaumcraft",
                "adv alchemical furnace",
                "thaumium alchemical furnace",
                "神秘炼金炉",
                "高级炼金炉");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("thaumcraft", "thaumicbases", "alchemy", "structure", "furnace");
        }

        @Override
        public boolean isAvailable() {
            return Access.thaumcraft() != null && Access.advAlchFurnace() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(alchemyFurnaceParameter());
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access tc = Access.requireThaumcraft();
            Block furnaceBlock = Access.advAlchFurnace();
            if (furnaceBlock == null) {
                throw new IllegalStateException("Thaumic Bases advAlchFurnace is not available on this client");
            }
            String mode = parameters.getOrDefault(PARAM_STATE, FURNACE_WITH_5_ALEMBICS);
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;

            // BlockAdvAlchemicalFurnace uses metadata as front side (3 = South/+Z).
            world.setBlock(ox, oy, oz, furnaceBlock, 3, 3);
            boolean lit = !FURNACE_IDLE.equals(mode);
            if (lit) {
                TileEntity furnaceTile = world.getTileEntity(ox, oy, oz);
                if (furnaceTile != null) {
                    tc.setIntField(furnaceTile, "furnaceBurnTime", 200);
                    tc.setIntField(furnaceTile, "vis", 20);
                }
            }
            int alembics = FURNACE_WITH_5_ALEMBICS.equals(mode) ? 5 : FURNACE_WITH_1_ALEMBIC.equals(mode) ? 1 : 0;
            for (int i = 1; i <= alembics; i++) {
                placeAlembic(tc, world, ox, oy + i, oz);
            }
            debugLines.add("Mode: " + mode + " (lit=" + lit + ", alembics=" + alembics + ")");
        }
    }

    private static void placeAlembic(Access tc, World world, int x, int y, int z) {
        world.setBlock(x, y, z, tc.blockMetalDevice, 1, 3);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) {
            tc.setIntField(tile, "facing", 3);
            tc.setObjectField(tile, "fd", ForgeDirection.SOUTH);
        }
    }

    private static void placeAuraNode(Access tc, World world, int x, int y, int z) {
        world.setBlock(x, y, z, tc.blockAiry, 0, 3);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) {
            tc.configureNode(tile, false);
        }
    }

    private static void placeJarNode(Access tc, World world, int x, int y, int z) {
        world.setBlock(x, y, z, tc.blockJar, 2, 3);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) {
            tc.configureNode(tile, true);
        }
    }

    private static void placeWardedSilverwoodLog(Access tc, World world, int x, int y, int z) {
        world.setBlock(x, y, z, tc.blockWarded, 0, 3);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile != null) {
            tc.setObjectField(tile, "block", tc.blockMagicalLog);
            tc.setByteField(tile, "blockMd", (byte) 1);
            tc.setIntField(tile, "owner", 0);
        }
    }

    /** Reflective access to Thaumcraft 4 (and optional Thaumic Bases / Thaumic Horizons). */
    private static final class Access {

        private static volatile boolean tcAttempted;
        private static volatile Access tcInstance;
        private static volatile boolean thAttempted;
        private static volatile HorizonsAccess thInstance;
        private static volatile boolean tbAttempted;
        private static volatile Block quicksilver;
        private static volatile Block advAlchFurnaceBlock;

        final Block blockAiry;
        final Block blockArcaneFurnace;
        final Block blockMetalDevice;
        final Block blockStoneDevice;
        final Block blockWoodenDevice;
        final Block blockCandle;
        final Block blockJar;
        final Block blockWarded;
        final Block blockCrystal;
        final Block blockCosmeticOpaque;
        final Block blockCosmeticSolid;
        final Block blockMagicalLog;
        final Block blockAlchemyFurnace;

        private final Class<?> wandManagerClass;
        private final Class<?> aspectClass;
        private final Class<?> aspectListClass;
        private final Method aspectListAdd;
        private final Object nodeTypeNormal;
        private final Object nodeModifierBright;
        private final Field tileNodeLocations;

        private Access(Block blockAiry, Block blockArcaneFurnace, Block blockMetalDevice, Block blockStoneDevice,
            Block blockWoodenDevice, Block blockCandle, Block blockJar, Block blockWarded, Block blockCrystal,
            Block blockCosmeticOpaque, Block blockCosmeticSolid, Block blockMagicalLog, Block blockAlchemyFurnace,
            Class<?> wandManagerClass, Class<?> aspectClass, Class<?> aspectListClass, Method aspectListAdd,
            Object nodeTypeNormal, Object nodeModifierBright, Field tileNodeLocations) {
            this.blockAiry = blockAiry;
            this.blockArcaneFurnace = blockArcaneFurnace;
            this.blockMetalDevice = blockMetalDevice;
            this.blockStoneDevice = blockStoneDevice;
            this.blockWoodenDevice = blockWoodenDevice;
            this.blockCandle = blockCandle;
            this.blockJar = blockJar;
            this.blockWarded = blockWarded;
            this.blockCrystal = blockCrystal;
            this.blockCosmeticOpaque = blockCosmeticOpaque;
            this.blockCosmeticSolid = blockCosmeticSolid;
            this.blockMagicalLog = blockMagicalLog;
            this.blockAlchemyFurnace = blockAlchemyFurnace;
            this.wandManagerClass = wandManagerClass;
            this.aspectClass = aspectClass;
            this.aspectListClass = aspectListClass;
            this.aspectListAdd = aspectListAdd;
            this.nodeTypeNormal = nodeTypeNormal;
            this.nodeModifierBright = nodeModifierBright;
            this.tileNodeLocations = tileNodeLocations;
        }

        static Access thaumcraft() {
            if (tcAttempted) return tcInstance;
            synchronized (Access.class) {
                if (!tcAttempted) {
                    tcInstance = resolveThaumcraft();
                    tcAttempted = true;
                }
                return tcInstance;
            }
        }

        static Access requireThaumcraft() {
            Access resolved = thaumcraft();
            if (resolved == null) throw new IllegalStateException("Thaumcraft 4 is not available on this client");
            return resolved;
        }

        static HorizonsAccess thaumicHorizons() {
            if (thAttempted) return thInstance;
            synchronized (Access.class) {
                if (!thAttempted) {
                    thInstance = HorizonsAccess.resolve();
                    thAttempted = true;
                }
                return thInstance;
            }
        }

        static HorizonsAccess requireThaumicHorizons() {
            HorizonsAccess resolved = thaumicHorizons();
            if (resolved == null) throw new IllegalStateException("Thaumic Horizons is not available on this client");
            return resolved;
        }

        static Block quicksilverBlock() {
            ensureThaumicBases();
            return quicksilver;
        }

        static Block advAlchFurnace() {
            ensureThaumicBases();
            return advAlchFurnaceBlock;
        }

        private static void ensureThaumicBases() {
            if (tbAttempted) return;
            synchronized (Access.class) {
                if (!tbAttempted) {
                    try {
                        Class<?> tbBlocks = Class
                            .forName("tb.init.TBBlocks", false, ThaumcraftMultiblockDefinitions.class.getClassLoader());
                        quicksilver = blockField(tbBlocks, "quicksilverBlock");
                        advAlchFurnaceBlock = blockField(tbBlocks, "advAlchFurnace");
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                        quicksilver = null;
                        advAlchFurnaceBlock = null;
                    } finally {
                        tbAttempted = true;
                    }
                }
            }
        }

        static void cleanupPreviewNodeLocation() {
            Access tc = thaumcraft();
            if (tc == null || tc.tileNodeLocations == null) return;
            try {
                Object map = tc.tileNodeLocations.get(null);
                if (map instanceof Map) {
                    ((Map<?, ?>) map).remove(PREVIEW_NODE_ID);
                }
            } catch (IllegalAccessException | RuntimeException ignored) {}
        }

        private static Access resolveThaumcraft() {
            if (!Loader.isModLoaded("Thaumcraft")) return null;
            try {
                ClassLoader loader = ThaumcraftMultiblockDefinitions.class.getClassLoader();
                Class<?> cfg = Class.forName("thaumcraft.common.config.ConfigBlocks", false, loader);
                Class<?> wandManager = Class.forName("thaumcraft.common.items.wands.WandManager", false, loader);
                Class<?> aspect = Class.forName("thaumcraft.api.aspects.Aspect", false, loader);
                Class<?> aspectList = Class.forName("thaumcraft.api.aspects.AspectList", false, loader);
                Method add = aspectList.getMethod("add", aspect, int.class);
                Class<?> nodeType = Class.forName("thaumcraft.api.nodes.NodeType", false, loader);
                Class<?> nodeModifier = Class.forName("thaumcraft.api.nodes.NodeModifier", false, loader);
                Object normal = enumConstant(nodeType, "NORMAL");
                Object bright = enumConstant(nodeModifier, "BRIGHT");
                Field locations = null;
                try {
                    Class<?> tileNode = Class.forName("thaumcraft.common.tiles.TileNode", false, loader);
                    locations = tileNode.getField("locations");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}

                Block airy = blockField(cfg, "blockAiry");
                Block arcaneFurnace = blockField(cfg, "blockArcaneFurnace");
                Block metalDevice = blockField(cfg, "blockMetalDevice");
                Block stoneDevice = blockField(cfg, "blockStoneDevice");
                Block woodenDevice = blockField(cfg, "blockWoodenDevice");
                Block candle = blockField(cfg, "blockCandle");
                Block jar = blockField(cfg, "blockJar");
                Block warded = blockField(cfg, "blockWarded");
                Block crystal = blockField(cfg, "blockCrystal");
                Block cosmeticOpaque = blockField(cfg, "blockCosmeticOpaque");
                Block cosmeticSolid = blockField(cfg, "blockCosmeticSolid");
                Block magicalLog = blockField(cfg, "blockMagicalLog");
                Block alchemyFurnace = blockField(cfg, "blockAlchemyFurnace");
                if (airy == null || arcaneFurnace == null
                    || metalDevice == null
                    || stoneDevice == null
                    || woodenDevice == null
                    || jar == null
                    || cosmeticSolid == null
                    || alchemyFurnace == null) {
                    return null;
                }
                return new Access(
                    airy,
                    arcaneFurnace,
                    metalDevice,
                    stoneDevice,
                    woodenDevice,
                    candle,
                    jar,
                    warded,
                    crystal,
                    cosmeticOpaque,
                    cosmeticSolid,
                    magicalLog,
                    alchemyFurnace,
                    wandManager,
                    aspect,
                    aspectList,
                    add,
                    normal,
                    bright,
                    locations);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn("Thaumcraft multiblock access unavailable", failure);
                return null;
            }
        }

        private static Block blockField(Class<?> owner, String name) throws ReflectiveOperationException {
            Object value = owner.getField(name)
                .get(null);
            return value instanceof Block ? (Block) value : null;
        }

        private static Object enumConstant(Class<?> enumClass, String name) {
            Object[] constants = enumClass.getEnumConstants();
            if (constants == null) return null;
            for (Object constant : constants) {
                if (name.equals(constant.toString())) return constant;
            }
            return constants.length > 0 ? constants[0] : null;
        }

        boolean invokeFit(String methodName, World world, int x, int y, int z) {
            try {
                Method method = wandManagerClass.getMethod(methodName, World.class, int.class, int.class, int.class);
                Object result = method.invoke(null, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
                return Boolean.TRUE.equals(result);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                throw new IllegalStateException("WandManager." + methodName + " failed", failure);
            }
        }

        void invokeReplace(String methodName, World world, int x, int y, int z) {
            try {
                Method method = wandManagerClass.getMethod(methodName, World.class, int.class, int.class, int.class);
                method.invoke(null, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                throw new IllegalStateException("WandManager." + methodName + " failed", failure);
            }
        }

        void configureNode(TileEntity tile, boolean isJar) {
            try {
                Object aspects = aspectListClass.getConstructor()
                    .newInstance();
                String[] primals = { "AIR", "EARTH", "FIRE", "WATER", "ORDER", "ENTROPY" };
                for (String primal : primals) {
                    Object aspect = aspectClass.getField(primal)
                        .get(null);
                    aspectListAdd.invoke(aspects, aspect, Integer.valueOf(25));
                }
                Class<?> type = tile.getClass();
                type.getMethod("setAspects", aspectListClass)
                    .invoke(tile, aspects);
                if (nodeTypeNormal != null) {
                    type.getMethod("setNodeType", nodeTypeNormal.getClass())
                        .invoke(tile, nodeTypeNormal);
                }
                if (nodeModifierBright != null) {
                    type.getMethod("setNodeModifier", nodeModifierBright.getClass())
                        .invoke(tile, nodeModifierBright);
                }
                if (isJar) {
                    type.getMethod("setId", String.class)
                        .invoke(tile, PREVIEW_NODE_ID);
                } else {
                    setObjectField(tile, "id", PREVIEW_NODE_ID);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn("Could not populate Thaumcraft node aspects on {}", tile.getClass(), failure);
            }
        }

        void setObjectField(Object target, String name, Object value) {
            try {
                Field field = findField(target.getClass(), name);
                if (field != null) {
                    field.setAccessible(true);
                    field.set(target, value);
                }
            } catch (IllegalAccessException | RuntimeException failure) {
                WikiShot.LOG.warn("Could not set {}.{}", target.getClass(), name, failure);
            }
        }

        void setIntField(Object target, String name, int value) {
            try {
                Field field = findField(target.getClass(), name);
                if (field != null) {
                    field.setAccessible(true);
                    field.setInt(target, value);
                }
            } catch (IllegalAccessException | RuntimeException failure) {
                WikiShot.LOG.warn("Could not set {}.{}", target.getClass(), name, failure);
            }
        }

        void setByteField(Object target, String name, byte value) {
            try {
                Field field = findField(target.getClass(), name);
                if (field != null) {
                    field.setAccessible(true);
                    field.setByte(target, value);
                }
            } catch (IllegalAccessException | RuntimeException failure) {
                WikiShot.LOG.warn("Could not set {}.{}", target.getClass(), name, failure);
            }
        }

        private static Field findField(Class<?> type, String name) {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                try {
                    return current.getDeclaredField(name);
                } catch (NoSuchFieldException ignored) {}
            }
            return null;
        }
    }

    /** Reflective access to Thaumic Horizons' WandManagerTH for the Curative Vat. */
    private static final class HorizonsAccess {

        private final Object wandManager;
        private final Method fitVatMethod;
        private final Method replaceVatMethod;

        private HorizonsAccess(Object wandManager, Method fitVatMethod, Method replaceVatMethod) {
            this.wandManager = wandManager;
            this.fitVatMethod = fitVatMethod;
            this.replaceVatMethod = replaceVatMethod;
        }

        static HorizonsAccess resolve() {
            if (!Loader.isModLoaded("ThaumicHorizons")) return null;
            try {
                ClassLoader loader = ThaumcraftMultiblockDefinitions.class.getClassLoader();
                Class<?> cls = Class
                    .forName("com.kentington.thaumichorizons.common.items.WandManagerTH", false, loader);
                Object instance = cls.getConstructor()
                    .newInstance();
                Method fitVat = cls.getDeclaredMethod("fitVat", World.class, int.class, int.class, int.class);
                Method replaceVat = cls.getDeclaredMethod("replaceVat", World.class, int.class, int.class, int.class);
                fitVat.setAccessible(true);
                replaceVat.setAccessible(true);
                return new HorizonsAccess(instance, fitVat, replaceVat);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn("Thaumic Horizons multiblock access unavailable", failure);
                return null;
            }
        }

        boolean fitVat(World world, int x, int y, int z) {
            try {
                Object result = fitVatMethod
                    .invoke(wandManager, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
                return Boolean.TRUE.equals(result);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                throw new IllegalStateException("WandManagerTH.fitVat failed", failure);
            }
        }

        void replaceVat(World world, int x, int y, int z) {
            try {
                replaceVatMethod.invoke(wandManager, world, Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                throw new IllegalStateException("WandManagerTH.replaceVat failed", failure);
            }
        }
    }
}
