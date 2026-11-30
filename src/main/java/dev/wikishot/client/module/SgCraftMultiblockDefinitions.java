package dev.wikishot.client.module;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.resources.I18n;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import cpw.mods.fml.common.Loader;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.selection.BlockPosition;

/**
 * SGCraft Stargate multiblock definition derived directly from {@code SGBaseBlock.pattern}, {@code SGBaseTE} and
 * {@code SGBaseTERenderer}.
 */
final class SgCraftMultiblockDefinitions {

    static final String PARAM_STATE = "state";
    static final String PARAM_RF_POWER = "rf_power";
    static final String STATE_CONNECTED = "connected";
    static final String STATE_CONNECTED_DHD = "connected_dhd";
    static final String STATE_IDLE = "idle";
    static final String STATE_IRIS_CLOSED = "iris_closed";
    static final String STATE_UNMERGED = "unmerged";
    static final String RF_POWER_ON = "rf_base";
    static final String RF_POWER_OFF = "no_base";

    // SGBaseBlock.pattern (rows 0..4 correspond to dy = 4..0; cols 0..4 correspond to dx = -2..2):
    // 0 = air, 1 = plain ring (sgRingBlock:0), 2 = chevron ring (sgRingBlock:1); bottom center is sgBaseBlock.
    private static final int[][] STARGATE_PATTERN = { { 2, 1, 2, 1, 2 }, { 1, 0, 0, 0, 1 }, { 2, 0, 0, 0, 2 },
        { 1, 0, 0, 0, 1 }, { 2, 1, 0, 1, 2 } };

    private SgCraftMultiblockDefinitions() {}

    static List<OtherMultiblockDefinition> createAll() {
        return Collections.<OtherMultiblockDefinition>singletonList(new StargateDefinition());
    }

    private static final class StargateDefinition implements OtherMultiblockDefinition {

        @Override
        public String subjectId() {
            return "sgcraft/stargate";
        }

        @Override
        public String modId() {
            return "SGCraft";
        }

        @Override
        public String englishName() {
            return "Stargate";
        }

        @Override
        public String chineseName() {
            return "星门";
        }

        @Override
        public String implementationClass() {
            return "gcewing.sg.tileentities.SGBaseTE";
        }

        @Override
        public List<String> searchAliases() {
            return Arrays.asList("sg", "sgcraft", "stargate", "dhd", "iris", "wormhole", "星门", "星际之门", "星门控制器", "事件视界");
        }

        @Override
        public List<String> tags() {
            return Arrays.asList("sgcraft", "multiblock", "structure", "stargate");
        }

        @Override
        public boolean isAvailable() {
            return Access.resolved() != null;
        }

        @Override
        public List<SubjectParameter> parameters() {
            List<SubjectParameterOption> stateOptions = Arrays.asList(
                new SubjectParameterOption(
                    STATE_CONNECTED,
                    I18n.format("gui.wikishot.other_multiblock.stargate.connected")),
                new SubjectParameterOption(
                    STATE_CONNECTED_DHD,
                    I18n.format("gui.wikishot.other_multiblock.stargate.connected_dhd")),
                new SubjectParameterOption(STATE_IDLE, I18n.format("gui.wikishot.other_multiblock.stargate.idle")),
                new SubjectParameterOption(
                    STATE_IRIS_CLOSED,
                    I18n.format("gui.wikishot.other_multiblock.stargate.iris_closed")),
                new SubjectParameterOption(
                    STATE_UNMERGED,
                    I18n.format("gui.wikishot.other_multiblock.stargate.unmerged")));
            List<SubjectParameterOption> powerOptions = Arrays.asList(
                new SubjectParameterOption(
                    RF_POWER_ON,
                    I18n.format("gui.wikishot.other_multiblock.stargate.rf_power.on")),
                new SubjectParameterOption(
                    RF_POWER_OFF,
                    I18n.format("gui.wikishot.other_multiblock.stargate.rf_power.off")));
            return Arrays.asList(
                SubjectParameter.enumeration(
                    PARAM_STATE,
                    I18n.format("gui.wikishot.other_multiblock.parameter.stargate"),
                    I18n.format("gui.wikishot.other_multiblock.parameter.stargate.tooltip"),
                    stateOptions,
                    STATE_CONNECTED),
                SubjectParameter.enumeration(
                    PARAM_RF_POWER,
                    I18n.format("gui.wikishot.other_multiblock.parameter.stargate_rf_power"),
                    I18n.format("gui.wikishot.other_multiblock.parameter.stargate_rf_power.tooltip"),
                    powerOptions,
                    RF_POWER_ON));
        }

        @Override
        public void build(World world, BlockPosition origin, Map<String, String> parameters, List<String> debugLines) {
            Access sg = Access.require();
            String state = parameters.getOrDefault(PARAM_STATE, STATE_CONNECTED);
            String rfPower = parameters.getOrDefault(PARAM_RF_POWER, RF_POWER_ON);
            boolean merged = !STATE_UNMERGED.equals(state);
            boolean connected = STATE_CONNECTED.equals(state) || STATE_CONNECTED_DHD.equals(state);
            boolean irisClosed = STATE_IRIS_CLOSED.equals(state);
            boolean withDhd = STATE_CONNECTED_DHD.equals(state);
            boolean withRfPower = RF_POWER_ON.equals(rfPower);

            int baseX = origin.x + 2;
            int baseY = origin.y + (withRfPower ? 1 : 0);
            int baseZ = origin.z;

            // Meta 0 = EnumFacing.SOUTH (+Z) in Orient4WaysByState (BaseUtils.horizontalFacings[0] == SOUTH).
            world.setBlock(baseX, baseY, baseZ, sg.sgBaseBlock, 0, 3);
            TileEntity baseTile = world.getTileEntity(baseX, baseY, baseZ);
            Object basePosVec = sg.newVector3i(baseX, baseY, baseZ);

            for (int dy = 0; dy < 5; dy++) {
                int[] row = STARGATE_PATTERN[4 - dy];
                for (int dx = -2; dx <= 2; dx++) {
                    if (dx == 0 && dy == 0) continue;
                    int cell = row[dx + 2];
                    if (cell == 0) continue;
                    int meta = cell == 2 ? 1 : 0;
                    int x = baseX + dx;
                    int y = baseY + dy;
                    world.setBlock(x, y, baseZ, sg.sgRingBlock, meta, 3);
                    if (merged) {
                        TileEntity ringTile = world.getTileEntity(x, y, baseZ);
                        if (ringTile != null) {
                            sg.setBoolean(ringTile, "isMerged", true);
                            sg.setObject(ringTile, "basePos", basePosVec);
                        }
                    }
                }
            }

            if (baseTile != null) {
                sg.setBoolean(baseTile, "isMerged", merged);
                if (merged) {
                    sg.setBoolean(baseTile, "hasChevronUpgrade", true);
                    if (connected) {
                        sg.setObject(baseTile, "state", sg.sgStateConnected);
                        sg.setInt(baseTile, "numEngagedChevrons", 9);
                    } else {
                        sg.setObject(baseTile, "state", sg.sgStateIdle);
                        sg.setInt(baseTile, "numEngagedChevrons", 0);
                    }
                    if (irisClosed) {
                        sg.setBoolean(baseTile, "hasIrisUpgrade", true);
                        sg.setObject(baseTile, "irisState", sg.irisStateClosed);
                        sg.setInt(baseTile, "irisPhase", 0);
                        sg.setInt(baseTile, "lastIrisPhase", 0);
                    }
                }
            }

            if (withRfPower) {
                if (sg.rfPowerUnit != null) {
                    world.setBlock(baseX, baseY - 1, baseZ, sg.rfPowerUnit, 0, 3);
                }
                if (sg.eioCapBank != null) {
                    world.setBlock(baseX + 1, baseY - 1, baseZ, sg.eioCapBank, sg.eioCreativeMeta, 3);
                    TileEntity capTile = world.getTileEntity(baseX + 1, baseY - 1, baseZ);
                    if (capTile != null && sg.eioCreativeType != null) {
                        sg.setObject(capTile, "type", sg.eioCreativeType);
                        sg.setInt(capTile, "energyStored", sg.eioCreativeEnergy);
                    }
                }
            }

            if (withDhd && sg.sgControllerBlock != null) {
                int dhdZ = baseZ + 3;
                // Meta 2 = EnumFacing.NORTH so the DHD console faces back toward the Stargate.
                world.setBlock(baseX, baseY, dhdZ, sg.sgControllerBlock, 2, 3);
                TileEntity dhdTile = world.getTileEntity(baseX, baseY, dhdZ);
                if (dhdTile != null) {
                    sg.setBoolean(dhdTile, "isLinkedToStargate", true);
                    sg.setObject(dhdTile, "linkedPos", basePosVec);
                }
                if (baseTile != null) {
                    sg.setBoolean(baseTile, "isLinkedToController", true);
                    sg.setObject(baseTile, "linkedPos", sg.newVector3i(baseX, baseY, dhdZ));
                }
            }

            debugLines.add(
                "State: " + state
                    + " (merged="
                    + merged
                    + ", connected="
                    + connected
                    + ", irisClosed="
                    + irisClosed
                    + ", dhd="
                    + withDhd
                    + ")");
        }
    }

    private static final class Access {

        private static volatile boolean attempted;
        private static volatile Access instance;

        final Block sgBaseBlock;
        final Block sgRingBlock;
        final Block sgControllerBlock;
        final Block rfPowerUnit;
        final Block eioCapBank;
        final Object eioCreativeType;
        final int eioCreativeMeta;
        final int eioCreativeEnergy;
        final Object sgStateIdle;
        final Object sgStateConnected;
        final Object irisStateClosed;
        private final Constructor<?> vector3iCtor;

        private Access(Block sgBaseBlock, Block sgRingBlock, Block sgControllerBlock, Block rfPowerUnit,
            Block eioCapBank, Object eioCreativeType, int eioCreativeMeta, int eioCreativeEnergy, Object sgStateIdle,
            Object sgStateConnected, Object irisStateClosed, Constructor<?> vector3iCtor) {
            this.sgBaseBlock = sgBaseBlock;
            this.sgRingBlock = sgRingBlock;
            this.sgControllerBlock = sgControllerBlock;
            this.rfPowerUnit = rfPowerUnit;
            this.eioCapBank = eioCapBank;
            this.eioCreativeType = eioCreativeType;
            this.eioCreativeMeta = eioCreativeMeta;
            this.eioCreativeEnergy = eioCreativeEnergy;
            this.sgStateIdle = sgStateIdle;
            this.sgStateConnected = sgStateConnected;
            this.irisStateClosed = irisStateClosed;
            this.vector3iCtor = vector3iCtor;
        }

        static Access resolved() {
            if (attempted) return instance;
            synchronized (Access.class) {
                if (!attempted) {
                    instance = resolve();
                    attempted = true;
                }
                return instance;
            }
        }

        static Access require() {
            Access access = resolved();
            if (access == null) throw new IllegalStateException("SGCraft is not available on this client");
            return access;
        }

        private static Access resolve() {
            if (!Loader.isModLoaded("SGCraft")) return null;
            try {
                ClassLoader loader = SgCraftMultiblockDefinitions.class.getClassLoader();
                Class<?> sgCraft = Class.forName("gcewing.sg.SGCraft", false, loader);
                Block base = blockField(sgCraft, "sgBaseBlock");
                Block ring = blockField(sgCraft, "sgRingBlock");
                Block controller = blockField(sgCraft, "sgControllerBlock");
                Block rfPower = optionalBlockField(sgCraft, "rfPowerUnit");
                if (base == null || ring == null) return null;

                Block capBank = null;
                Object creativeType = null;
                int creativeMeta = 0;
                int creativeEnergy = 0;
                if (Loader.isModLoaded("EnderIO")) {
                    try {
                        Class<?> eio = Class.forName("crazypants.enderio.EnderIO", false, loader);
                        capBank = optionalBlockField(eio, "blockCapBank");
                        Class<?> capBankType = Class
                            .forName("crazypants.enderio.machine.capbank.CapBankType", false, loader);
                        creativeType = capBankType.getField("CREATIVE")
                            .get(null);
                        Object meta = capBankType.getMethod("getMetaFromType", capBankType)
                            .invoke(null, creativeType);
                        if (meta instanceof Integer) creativeMeta = ((Integer) meta).intValue();
                        Object maxStored = capBankType.getMethod("getMaxEnergyStored")
                            .invoke(creativeType);
                        if (maxStored instanceof Integer) creativeEnergy = ((Integer) maxStored).intValue();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                        capBank = null;
                        creativeType = null;
                    }
                }

                Class<?> sgState = Class.forName("gcewing.sg.SGState", false, loader);
                Class<?> irisState = Class.forName("gcewing.sg.IrisState", false, loader);
                Class<?> vec3i = Class.forName("org.joml.Vector3i", false, loader);
                Constructor<?> vecCtor = vec3i.getConstructor(int.class, int.class, int.class);
                Object idle = enumConstant(sgState, "Idle");
                Object connected = enumConstant(sgState, "Connected");
                Object closed = enumConstant(irisState, "Closed");
                if (idle == null || connected == null || closed == null) return null;
                return new Access(
                    base,
                    ring,
                    controller,
                    rfPower,
                    capBank,
                    creativeType,
                    creativeMeta,
                    creativeEnergy,
                    idle,
                    connected,
                    closed,
                    vecCtor);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                WikiShot.LOG.warn("SGCraft multiblock access unavailable", failure);
                return null;
            }
        }

        Object newVector3i(int x, int y, int z) {
            try {
                return vector3iCtor.newInstance(Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z));
            } catch (ReflectiveOperationException | RuntimeException failure) {
                throw new IllegalStateException("Could not construct org.joml.Vector3i", failure);
            }
        }

        void setBoolean(Object target, String name, boolean value) {
            try {
                Field field = findField(target.getClass(), name);
                if (field != null) {
                    field.setAccessible(true);
                    field.setBoolean(target, value);
                }
            } catch (IllegalAccessException | RuntimeException failure) {
                WikiShot.LOG.warn("Could not set {}.{}", target.getClass(), name, failure);
            }
        }

        void setInt(Object target, String name, int value) {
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

        void setObject(Object target, String name, Object value) {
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

        private static Block blockField(Class<?> owner, String name) throws ReflectiveOperationException {
            Object value = owner.getField(name)
                .get(null);
            return value instanceof Block ? (Block) value : null;
        }

        private static Block optionalBlockField(Class<?> owner, String name) {
            try {
                return blockField(owner, name);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }

        private static Object enumConstant(Class<?> enumClass, String name) {
            Object[] constants = enumClass.getEnumConstants();
            if (constants == null) return null;
            for (Object constant : constants) {
                if (name.equals(constant.toString())) return constant;
            }
            return null;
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
}
