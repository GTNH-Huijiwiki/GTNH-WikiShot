package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.registry.GameRegistry;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.selection.BlockPosition;

/**
 * GregTech multiblock controllers that do not describe their structure to StructureLib, so the GT module cannot build
 * them. Each is laid out here from the machine's own validity check.
 */
final class GtExtraStructureDefinitions {

    private static final int PLACE_FLAGS = 3;
    /** The controller's registry slot, the number in its item key {@code gregtech:gt.blockmachines:<slot>}. */
    private static final int CHARCOAL_PIT_SLOT = 1155;

    private GtExtraStructureDefinitions() {}

    static List<OtherMultiblockDefinition> createAll() {
        List<OtherMultiblockDefinition> all = new ArrayList<>();
        all.add(new CharcoalPit());
        all.add(new LongDistancePipeline());
        all.add(new CleanroomShowcase());
        return Collections.unmodifiableList(all);
    }

    /** Places a GregTech machine the way a player does, with the machine item used on the face of a support block. */
    private static void placeMachine(World world, int slot, int x, int y, int z) {
        placeMachine(world, slot, x, y, z, null);
    }

    private static void placeMachine(World world, int slot, int x, int y, int z, ForgeDirection facing) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) throw new IllegalStateException("GregTech is not available");
        Object prototype = access.registryEntry(slot);
        if (prototype == null) throw new IllegalStateException("No GregTech machine in slot " + slot);
        try {
            ItemStack stack = access.stackForm(prototype, 1L);
            if (world instanceof MultiblockPreviewWorld && ((MultiblockPreviewWorld) world).previewActor() != null) {
                // Placing against the top face of the block under the target position puts the machine at (x, y, z).
                stack.copy()
                    .getItem()
                    .onItemUse(
                        stack.copy(),
                        ((MultiblockPreviewWorld) world).previewActor(),
                        world,
                        x,
                        y - 1,
                        z,
                        1,
                        0.5F,
                        0.5F,
                        0.5F);
            }
            if (!access.isGregTechTileEntity(world.getTileEntity(x, y, z))) {
                world.setBlock(x, y, z, access.machineBlock(), access.tileEntityBaseType(prototype), 0);
            }
            Object base = world.getTileEntity(x, y, z);
            if (access.metaTileEntityOf(base) == null) {
                access.setMetaTileEntity(base, access.newMetaEntity(prototype, base));
            }
            if (facing != null) access.setFrontFacing(base, facing);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                "Cannot place GregTech machine " + slot,
                GtMultiblockAccess.unwrap(failure));
        }
    }

    /**
     * Charcoal Pile Igniter: a mound of logs wrapped in dirt, standing on bricks, with the igniter on top of one log.
     * The machine's check walks outward from the log under it and needs dirt or grass on every side of every log, the
     * igniter or dirt above, and brick under the lowest logs. This is a 3x3 pile two logs high.
     */
    private static final class CharcoalPit implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "gregtech/charcoal_pit";
        }

        @Override
        public String modId() {
            return "gregtech";
        }

        @Override
        public String englishName() {
            return "Charcoal Pile Igniter";
        }

        @Override
        public String chineseName() {
            return "木炭堆点火器";
        }

        @Override
        public String implementationClass() {
            return "gregtech.common.tileentities.machines.multi.MTECharcoalPit";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("charcoal pit", "charcoal pile", "木炭堆", "点火器");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("gregtech", "multiblock", "structure");
        }

        @Override
        public boolean isAvailable() {
            return GtMultiblockAccess.resolved() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.emptyList();
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean pile = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                    if (pile) {
                        world.setBlock(ox + dx, oy - 3, oz + dz, Blocks.brick_block, 0, PLACE_FLAGS);
                        world.setBlock(ox + dx, oy - 2, oz + dz, Blocks.log, 0, PLACE_FLAGS);
                        world.setBlock(ox + dx, oy - 1, oz + dz, Blocks.log, 0, PLACE_FLAGS);
                        if (dx != 0 || dz != 0) world.setBlock(ox + dx, oy, oz + dz, Blocks.grass, 0, PLACE_FLAGS);
                    } else {
                        Block wall = Blocks.dirt;
                        world.setBlock(ox + dx, oy - 2, oz + dz, wall, 0, PLACE_FLAGS);
                        world.setBlock(ox + dx, oy - 1, oz + dz, Blocks.grass, 0, PLACE_FLAGS);
                    }
                }
            }
            placeMachine(world, CHARCOAL_PIT_SLOT, ox, oy, oz);
            debugLines.add("Charcoal pile: 3x3 logs, two layers, igniter slot " + CHARCOAL_PIT_SLOT);
            WikiShot.LOG.info("Charcoal pile igniter structure built");
        }
    }

    /**
     * Long distance pipeline (schematic): an endpoint, a run of pipe blocks and a second endpoint in a straight line.
     * Fluid endpoints are slot 2700 with pipe data 0, item endpoints slot 2701 with pipe data 1.
     */
    private static final class LongDistancePipeline implements OtherMultiblockDefinition {

        private static final String PARAM_KIND = "kind";
        private static final String KIND_FLUID = "fluid";
        private static final String KIND_ITEM = "item";

        @Override
        public String subjectId() {
            return "gregtech/long_distance_pipeline";
        }

        @Override
        public String modId() {
            return "gregtech";
        }

        @Override
        public String englishName() {
            return "Long Distance Pipeline";
        }

        @Override
        public String chineseName() {
            return "长距离管道";
        }

        @Override
        public String implementationClass() {
            return "gregtech.common.tileentities.machines.long_distance.MTELongDistancePipelineBase";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("long distance pipeline", "长距离管道", "长距离物品管道", "长距离流体管道");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("gregtech", "pipeline", "structure");
        }

        @Override
        public boolean isAvailable() {
            return GtMultiblockAccess.resolved() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.singletonList(
                SubjectParameter.enumeration(
                    PARAM_KIND,
                    "Kind",
                    "Fluid or item pipeline",
                    Arrays.asList(
                        new SubjectParameterOption(KIND_FLUID, "Fluid"),
                        new SubjectParameterOption(KIND_ITEM, "Item")),
                    KIND_FLUID));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            boolean item = KIND_ITEM.equals(parameterValues.get(PARAM_KIND));
            Block pipe = GameRegistry.findBlock("gregtech", "gt.block.longdistancepipe");
            if (pipe == null) throw new IllegalStateException("Missing block gt.block.longdistancepipe");
            int slot = item ? 2701 : 2700;
            int run = 6;
            for (int dx = 0; dx <= run + 1; dx++) {
                // A row of stone under the line: the machines are placed against it, as a player would.
                world.setBlock(origin.x + dx, origin.y - 1, origin.z, Blocks.stone, 0, PLACE_FLAGS);
            }
            for (int dx = 1; dx <= run; dx++) {
                world.setBlock(origin.x + dx, origin.y, origin.z, pipe, item ? 1 : 0, PLACE_FLAGS);
            }
            placeMachine(world, slot, origin.x, origin.y, origin.z, ForgeDirection.EAST);
            placeMachine(world, slot, origin.x + run + 1, origin.y, origin.z, ForgeDirection.WEST);
            debugLines.add("Long distance pipeline: " + (item ? "item" : "fluid") + ", " + run + " pipe blocks");
        }
    }

    /**
     * Cleanroom for the body text: a 9x7x6 room of plascrete with filter casings in the ceiling, the controller in the
     * middle of the top layer, an energy hatch and a maintenance hatch in the south wall, glass windows, and a
     * machine standing inside.
     */
    private static final class CleanroomShowcase implements OtherMultiblockDefinition {

        private static final int CONTROLLER_SLOT = 1172;
        private static final int ENERGY_HATCH_HV_SLOT = 43;
        private static final int MAINTENANCE_HATCH_SLOT = 90;
        private static final int ASSEMBLER_HV_SLOT = 213;

        private static void replaceBlock(World world, int x, int y, int z, Block block, int meta) {
            if (block != null) world.setBlock(x, y, z, block, meta, PLACE_FLAGS);
        }

        @Override
        public String subjectId() {
            return "gregtech/cleanroom_showcase";
        }

        @Override
        public String modId() {
            return "gregtech";
        }

        @Override
        public String englishName() {
            return "Cleanroom with optional blocks";
        }

        @Override
        public String chineseName() {
            return "超净间（含可选方块）";
        }

        @Override
        public String implementationClass() {
            return "gregtech.common.tileentities.machines.multi.MTECleanroom";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("cleanroom", "超净间");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("gregtech", "cleanroom", "structure");
        }

        @Override
        public boolean isAvailable() {
            return GtMultiblockAccess.resolved() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            return Collections.emptyList();
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameterValues,
            List<String> debugLines) {
            Block plascrete = GameRegistry.findBlock("gregtech", "gt.blockreinforced");
            Block filter = GameRegistry.findBlock("gregtech", "gt.blockcasings3");
            Block glass = GameRegistry.findBlock("bartworks", "BW_GlasBlocks");
            Block ethereal = GameRegistry.findBlock("ExtraUtilities", "etherealglass");
            Block warded = GameRegistry.findBlock("Thaumcraft", "blockCosmeticOpaque");
            Block elevator = GameRegistry.findBlock("OpenBlocks", "elevator");
            Block anchor = GameRegistry.findBlock("EnderIO", "blockTravelAnchor");
            if (plascrete == null || filter == null) throw new IllegalStateException("Missing cleanroom blocks");
            int ox = origin.x;
            int oy = origin.y;
            int oz = origin.z;
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    for (int dy = 0; dy <= 5; dy++) {
                        boolean wall = Math.abs(dx) == 4 || Math.abs(dz) == 3 || dy == 0 || dy == 5;
                        if (!wall) continue;
                        Block block = plascrete;
                        int meta = 2;
                        if (dy == 5 && Math.abs(dx) < 4 && Math.abs(dz) < 3) {
                            block = filter;
                            meta = 11;
                        }
                        world.setBlock(ox + dx, oy + dy, oz + dz, block, meta, PLACE_FLAGS);
                    }
                }
            }
            // Replacement blocks the cleanroom accepts, kept to what a player would build: a row of windows on the
            // south wall (ineffable glass left, borosilicate right), a window band on the east wall, hatches in
            // the bottom row, and the elevator and travel anchor, which only work as floor blocks, side by side in
            // the floor's edge row.
            for (int dx = -3; dx <= -1; dx++) {
                replaceBlock(world, ox + dx, oy + 2, oz + 3, ethereal, 0);
                replaceBlock(world, ox + dx, oy + 3, oz + 3, ethereal, 0);
            }
            for (int dx = 1; dx <= 3; dx++) {
                replaceBlock(world, ox + dx, oy + 2, oz + 3, glass, 4);
                replaceBlock(world, ox + dx, oy + 3, oz + 3, glass, 4);
            }
            for (int dz = -1; dz <= 1; dz++) {
                replaceBlock(world, ox + 4, oy + 2, oz + dz, warded, 2);
                replaceBlock(world, ox + 4, oy + 3, oz + dz, warded, 2);
            }
            replaceBlock(world, ox + 2, oy, oz + 3, elevator, 0);
            replaceBlock(world, ox + 3, oy, oz + 3, anchor, 0);
            world.setBlock(ox - 3, oy + 1, oz + 3, Blocks.air, 0, PLACE_FLAGS);
            world.setBlock(ox - 2, oy + 1, oz + 3, Blocks.air, 0, PLACE_FLAGS);
            placeMachine(world, ENERGY_HATCH_HV_SLOT, ox - 3, oy + 1, oz + 3, ForgeDirection.SOUTH);
            placeMachine(world, MAINTENANCE_HATCH_SLOT, ox - 2, oy + 1, oz + 3, ForgeDirection.SOUTH);
            // A machine inside, on the floor.
            placeMachine(world, ASSEMBLER_HV_SLOT, ox - 2, oy + 1, oz - 1, ForgeDirection.SOUTH);
            // The controller replaces the middle filter casing of the ceiling; a stone block carries it while it is
            // placed.
            world.setBlock(ox, oy + 5, oz, Blocks.air, 0, PLACE_FLAGS);
            world.setBlock(ox, oy + 4, oz, Blocks.stone, 0, PLACE_FLAGS);
            placeMachine(world, CONTROLLER_SLOT, ox, oy + 5, oz, ForgeDirection.UP);
            world.setBlock(ox, oy + 4, oz, Blocks.air, 0, PLACE_FLAGS);
            debugLines.add("Cleanroom showcase: 9x7x6, controller slot " + CONTROLLER_SLOT);
        }
    }
}
