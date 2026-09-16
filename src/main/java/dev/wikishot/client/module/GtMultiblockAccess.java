package dev.wikishot.client.module;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import dev.wikishot.WikiShot;

/**
 * The only place the formal multiblock module names GregTech or StructureLib.
 *
 * <p>
 * WikiShot has no compile-time dependency on either mod and has to keep working when they are absent, so every
 * interface below is reached by name. Everything used here is a mod's own public API — the interfaces GregTech
 * machines implement, the static helpers StructureLib publishes for exactly this purpose, and the registry array
 * GregTech itself iterates — and nothing reads or writes a private field. That distinction matters: the moment
 * this file started poking at private structure internals it would break on every pack update in ways a user
 * could not diagnose.
 * </p>
 *
 * <p>
 * Resolution is all-or-nothing per capability and is cached. A missing class or method disables the module with
 * one precise log line naming what was missing, rather than throwing somewhere deep inside a preview.
 * </p>
 *
 * <p>
 * Names are matched against GregTech 5.09.54.91 and StructureLib 1.4.42 as shipped in GT New Horizons
 * 2.9.0-beta-1. This is the one file to revisit when the pack moves.
 * </p>
 */
final class GtMultiblockAccess {

    static final String GREGTECH_API = "gregtech.api.GregTechAPI";
    static final String I_META_TILE_ENTITY = "gregtech.api.interfaces.metatileentity.IMetaTileEntity";
    static final String I_GREGTECH_TILE_ENTITY = "gregtech.api.interfaces.tileentity.IGregTechTileEntity";
    static final String I_TURNABLE = "gregtech.api.interfaces.tileentity.ITurnable";
    static final String I_NEI_PREVIEW_MODIFIER = "gregtech.api.interfaces.INEIPreviewModifier";
    static final String I_CONSTRUCTABLE = "com.gtnewhorizon.structurelib.alignment.constructable.IConstructable";
    static final String I_SURVIVAL_CONSTRUCTABLE = "com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable";
    static final String I_ITEM_SOURCE = "com.gtnewhorizon.structurelib.structure.IItemSource";
    static final String I_SURVIVAL_BUILD_ENVIRONMENT = "com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment";
    static final String CHANNEL_DATA_ACCESSOR = "com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor";
    static final String STRUCTURE_LIB_API = "com.gtnewhorizon.structurelib.StructureLibAPI";
    static final String RUNNABLE_MACHINE_UPDATE = "gregtech.api.threads.RunnableMachineUpdate";

    private static final Map<String, Boolean> LOGGED = new ConcurrentHashMap<>();
    private static volatile Resolved resolved;

    private GtMultiblockAccess() {}

    /** Everything the module needs, resolved once; {@code null} when the host pack cannot support the module. */
    static Resolved resolved() {
        Resolved current = resolved;
        if (current == null) {
            synchronized (GtMultiblockAccess.class) {
                current = resolved;
                if (current == null) {
                    current = Resolved.create();
                    resolved = current;
                }
            }
        }
        return current.usable ? current : null;
    }

    /** Human-readable explanation of why {@link #resolved()} is null, for the GUI and the log. */
    static String unavailableReason() {
        Resolved current = resolved;
        if (current == null) {
            resolved();
            current = resolved;
        }
        return current == null ? "GregTech integration could not be resolved" : current.failure;
    }

    static void logOnce(String key, String message, Object... arguments) {
        if (LOGGED.putIfAbsent(key, Boolean.TRUE) != null) return;
        WikiShot.LOG.info(message, arguments);
    }

    /** Immutable bundle of resolved reflective handles. */
    static final class Resolved {

        final boolean usable;
        final String failure;

        final Class<?> metaTileEntityType;
        final Class<?> gregTechTileEntityType;
        final Class<?> turnableType;
        final Class<?> neiPreviewModifierType;
        final Class<?> constructableType;
        final Class<?> survivalConstructableType;
        final Class<?> itemSourceType;
        final Class<?> survivalBuildEnvironmentType;

        private final Object[] metaTileEntities;
        private final Block machineBlock;
        private final Item hologramItem;

        private final Method getStackForm;
        private final Method getMetaName;
        private final Method getLocalName;
        private final Method getTileEntityBaseType;
        private final Method newMetaEntity;
        private final Method getMetaTileEntity;
        private final Method setMetaTileEntity;
        private final Method setFrontFacing;
        private final Method onPreviewConstruct;
        private final Method onPreviewStructureComplete;
        private final Method construct;
        private final Method survivalConstruct;
        private final Method createEnvironment;
        private final Method setChannelData;
        private final Method unsetChannelData;
        private final Method isMachineUpdateEnabled;
        private final Method setMachineUpdateEnabled;

        private Resolved(String failure) {
            this.usable = false;
            this.failure = failure;
            this.metaTileEntityType = null;
            this.gregTechTileEntityType = null;
            this.turnableType = null;
            this.neiPreviewModifierType = null;
            this.constructableType = null;
            this.survivalConstructableType = null;
            this.itemSourceType = null;
            this.survivalBuildEnvironmentType = null;
            this.metaTileEntities = null;
            this.machineBlock = null;
            this.hologramItem = null;
            this.getStackForm = null;
            this.getMetaName = null;
            this.getLocalName = null;
            this.getTileEntityBaseType = null;
            this.newMetaEntity = null;
            this.getMetaTileEntity = null;
            this.setMetaTileEntity = null;
            this.setFrontFacing = null;
            this.onPreviewConstruct = null;
            this.onPreviewStructureComplete = null;
            this.construct = null;
            this.survivalConstruct = null;
            this.createEnvironment = null;
            this.setChannelData = null;
            this.unsetChannelData = null;
            this.isMachineUpdateEnabled = null;
            this.setMachineUpdateEnabled = null;
        }

        private Resolved(Map<String, Object> parts) {
            this.usable = true;
            this.failure = "";
            this.metaTileEntityType = (Class<?>) parts.get(I_META_TILE_ENTITY);
            this.gregTechTileEntityType = (Class<?>) parts.get(I_GREGTECH_TILE_ENTITY);
            this.turnableType = (Class<?>) parts.get(I_TURNABLE);
            this.neiPreviewModifierType = (Class<?>) parts.get(I_NEI_PREVIEW_MODIFIER);
            this.constructableType = (Class<?>) parts.get(I_CONSTRUCTABLE);
            this.survivalConstructableType = (Class<?>) parts.get(I_SURVIVAL_CONSTRUCTABLE);
            this.itemSourceType = (Class<?>) parts.get(I_ITEM_SOURCE);
            this.survivalBuildEnvironmentType = (Class<?>) parts.get(I_SURVIVAL_BUILD_ENVIRONMENT);
            this.metaTileEntities = (Object[]) parts.get("METATILEENTITIES");
            this.machineBlock = (Block) parts.get("sBlockMachines");
            this.hologramItem = (Item) parts.get("hologram");
            this.getStackForm = (Method) parts.get("getStackForm");
            this.getMetaName = (Method) parts.get("getMetaName");
            this.getLocalName = (Method) parts.get("getLocalName");
            this.getTileEntityBaseType = (Method) parts.get("getTileEntityBaseType");
            this.newMetaEntity = (Method) parts.get("newMetaEntity");
            this.getMetaTileEntity = (Method) parts.get("getMetaTileEntity");
            this.setMetaTileEntity = (Method) parts.get("setMetaTileEntity");
            this.setFrontFacing = (Method) parts.get("setFrontFacing");
            this.onPreviewConstruct = (Method) parts.get("onPreviewConstruct");
            this.onPreviewStructureComplete = (Method) parts.get("onPreviewStructureComplete");
            this.construct = (Method) parts.get("construct");
            this.survivalConstruct = (Method) parts.get("survivalConstruct");
            this.createEnvironment = (Method) parts.get("createEnvironment");
            this.setChannelData = (Method) parts.get("setChannelData");
            this.unsetChannelData = (Method) parts.get("unsetChannelData");
            this.isMachineUpdateEnabled = (Method) parts.get("isMachineUpdateEnabled");
            this.setMachineUpdateEnabled = (Method) parts.get("setMachineUpdateEnabled");
        }

        private static Resolved create() {
            Map<String, Object> parts = new HashMap<>();
            try {
                Class<?> gregTechApi = type(GREGTECH_API);
                Class<?> metaTileEntity = type(I_META_TILE_ENTITY);
                Class<?> gregTechTileEntity = type(I_GREGTECH_TILE_ENTITY);
                Class<?> turnable = type(I_TURNABLE);
                Class<?> previewModifier = type(I_NEI_PREVIEW_MODIFIER);
                Class<?> constructable = type(I_CONSTRUCTABLE);
                Class<?> survivalConstructable = type(I_SURVIVAL_CONSTRUCTABLE);
                Class<?> itemSource = type(I_ITEM_SOURCE);
                Class<?> buildEnvironment = type(I_SURVIVAL_BUILD_ENVIRONMENT);
                Class<?> channelData = type(CHANNEL_DATA_ACCESSOR);
                Class<?> structureLibApi = type(STRUCTURE_LIB_API);
                Class<?> machineUpdate = type(RUNNABLE_MACHINE_UPDATE);

                parts.put(I_META_TILE_ENTITY, metaTileEntity);
                parts.put(I_GREGTECH_TILE_ENTITY, gregTechTileEntity);
                parts.put(I_TURNABLE, turnable);
                parts.put(I_NEI_PREVIEW_MODIFIER, previewModifier);
                parts.put(I_CONSTRUCTABLE, constructable);
                parts.put(I_SURVIVAL_CONSTRUCTABLE, survivalConstructable);
                parts.put(I_ITEM_SOURCE, itemSource);
                parts.put(I_SURVIVAL_BUILD_ENVIRONMENT, buildEnvironment);

                Object registry = staticField(gregTechApi, "METATILEENTITIES");
                if (!(registry instanceof Object[])) {
                    return new Resolved("GregTechAPI.METATILEENTITIES is not an array");
                }
                parts.put("METATILEENTITIES", registry);
                Object machines = staticField(gregTechApi, "sBlockMachines");
                if (!(machines instanceof Block)) {
                    return new Resolved("GregTechAPI.sBlockMachines is not a Block");
                }
                parts.put("sBlockMachines", machines);
                Object hologram = structureLibApi.getMethod("getDefaultHologramItem")
                    .invoke(null);
                if (!(hologram instanceof Item)) {
                    return new Resolved("StructureLibAPI.getDefaultHologramItem() did not return an Item");
                }
                parts.put("hologram", hologram);

                parts.put("getStackForm", metaTileEntity.getMethod("getStackForm", long.class));
                parts.put("getMetaName", metaTileEntity.getMethod("getMetaName"));
                parts.put("getLocalName", metaTileEntity.getMethod("getLocalName"));
                parts.put("getTileEntityBaseType", metaTileEntity.getMethod("getTileEntityBaseType"));
                parts.put("newMetaEntity", metaTileEntity.getMethod("newMetaEntity", gregTechTileEntity));
                parts.put("getMetaTileEntity", gregTechTileEntity.getMethod("getMetaTileEntity"));
                parts.put("setMetaTileEntity", gregTechTileEntity.getMethod("setMetaTileEntity", metaTileEntity));
                parts.put("setFrontFacing", turnable.getMethod("setFrontFacing", ForgeDirection.class));
                parts.put("onPreviewConstruct", previewModifier.getMethod("onPreviewConstruct", ItemStack.class));
                parts.put(
                    "onPreviewStructureComplete",
                    previewModifier.getMethod("onPreviewStructureComplete", ItemStack.class));
                parts.put("construct", constructable.getMethod("construct", ItemStack.class, boolean.class));
                parts.put(
                    "survivalConstruct",
                    survivalConstructable.getMethod("survivalConstruct", ItemStack.class, int.class, buildEnvironment));
                parts.put("createEnvironment", buildEnvironment.getMethod("create", itemSource, EntityPlayer.class));
                parts.put(
                    "setChannelData",
                    channelData.getMethod("setChannelData", ItemStack.class, String.class, int.class));
                parts.put("unsetChannelData", channelData.getMethod("unsetChannelData", ItemStack.class, String.class));
                parts.put("isMachineUpdateEnabled", machineUpdate.getMethod("isCurrentThreadEnabled"));
                parts.put("setMachineUpdateEnabled", machineUpdate.getMethod("setCurrentThreadEnabled", boolean.class));
                return new Resolved(parts);
            } catch (ClassNotFoundException missingClass) {
                return new Resolved("Class not found: " + missingClass.getMessage());
            } catch (NoSuchMethodException | NoSuchFieldException missingMember) {
                return new Resolved("Member not found: " + missingMember.getMessage());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                return new Resolved(
                    failure.getClass()
                        .getSimpleName() + ": "
                        + failure.getMessage());
            }
        }

        int registrySize() {
            return Array.getLength(metaTileEntities);
        }

        Object registryEntry(int index) {
            return metaTileEntities[index];
        }

        Block machineBlock() {
            return machineBlock;
        }

        /** A fresh StructureLib hologram stack, the trigger GregTech's own construct methods expect. */
        ItemStack newTriggerStack(int stackSize) {
            ItemStack stack = new ItemStack(hologramItem);
            stack.stackSize = Math.max(1, stackSize);
            return stack;
        }

        /** The hologram item itself, for callers that need to build an instrumented trigger of their own. */
        Item hologramItem() {
            return hologramItem;
        }

        boolean isConstructable(Object candidate) {
            return constructableType.isInstance(candidate);
        }

        boolean isSurvivalConstructable(Object candidate) {
            return survivalConstructableType.isInstance(candidate);
        }

        boolean isPreviewModifier(Object candidate) {
            return neiPreviewModifierType.isInstance(candidate);
        }

        boolean isGregTechTileEntity(Object candidate) {
            return gregTechTileEntityType.isInstance(candidate);
        }

        ItemStack stackForm(Object mte, long amount) throws ReflectiveOperationException {
            Object stack = getStackForm.invoke(mte, Long.valueOf(amount));
            return stack instanceof ItemStack ? (ItemStack) stack : null;
        }

        String metaName(Object mte) throws ReflectiveOperationException {
            Object value = getMetaName.invoke(mte);
            return value == null ? "" : value.toString();
        }

        String localName(Object mte) throws ReflectiveOperationException {
            Object value = getLocalName.invoke(mte);
            return value == null ? "" : value.toString();
        }

        int tileEntityBaseType(Object mte) throws ReflectiveOperationException {
            Object value = getTileEntityBaseType.invoke(mte);
            return value instanceof Number ? ((Number) value).intValue() : 0;
        }

        Object newMetaEntity(Object prototype, Object gregTechTileEntity) throws ReflectiveOperationException {
            return newMetaEntity.invoke(prototype, gregTechTileEntity);
        }

        Object metaTileEntityOf(Object gregTechTileEntity) throws ReflectiveOperationException {
            return getMetaTileEntity.invoke(gregTechTileEntity);
        }

        void setMetaTileEntity(Object gregTechTileEntity, Object mte) throws ReflectiveOperationException {
            setMetaTileEntity.invoke(gregTechTileEntity, mte);
        }

        void setFrontFacing(Object turnable, ForgeDirection facing) throws ReflectiveOperationException {
            setFrontFacing.invoke(turnable, facing);
        }

        void previewConstruct(Object mte, ItemStack trigger) throws ReflectiveOperationException {
            onPreviewConstruct.invoke(mte, trigger);
        }

        void previewStructureComplete(Object mte, ItemStack trigger) throws ReflectiveOperationException {
            onPreviewStructureComplete.invoke(mte, trigger);
        }

        void construct(Object mte, ItemStack trigger, boolean hintsOnly) throws ReflectiveOperationException {
            construct.invoke(mte, trigger, Boolean.valueOf(hintsOnly));
        }

        int survivalConstruct(Object mte, ItemStack trigger, int elementBudget, Object environment)
            throws ReflectiveOperationException {
            Object value = survivalConstruct.invoke(mte, trigger, Integer.valueOf(elementBudget), environment);
            return value instanceof Number ? ((Number) value).intValue() : 0;
        }

        Object createSurvivalEnvironment(Object itemSource, EntityPlayer actor) throws ReflectiveOperationException {
            return createEnvironment.invoke(null, itemSource, actor);
        }

        void setChannelData(ItemStack trigger, String channel, int tier) throws ReflectiveOperationException {
            setChannelData.invoke(null, trigger, channel, Integer.valueOf(tier));
        }

        void unsetChannelData(ItemStack trigger, String channel) throws ReflectiveOperationException {
            unsetChannelData.invoke(null, trigger, channel);
        }

        boolean machineUpdateEnabled() throws ReflectiveOperationException {
            Object value = isMachineUpdateEnabled.invoke(null);
            return value instanceof Boolean && ((Boolean) value).booleanValue();
        }

        void setMachineUpdateEnabled(boolean enabled) throws ReflectiveOperationException {
            setMachineUpdateEnabled.invoke(null, Boolean.valueOf(enabled));
        }

        /**
         * A creative {@code IItemSource} built as a dynamic proxy, because WikiShot cannot implement a
         * StructureLib interface it does not compile against.
         *
         * <p>
         * It answers the concrete-stack half of the contract — {@code takeOne(ItemStack, boolean)} and
         * {@code takeAll(ItemStack, boolean)}, which is what {@code StructureUtility.survivalPlaceBlock} asks —
         * with "yes, always". It deliberately refuses the predicate half: turning an arbitrary
         * {@code Predicate<ItemStack>} into a matching stack needs a full item index, and a wrong stack would
         * place the wrong block. Refusing is the safe answer, but it is not a complete one: an element that only
         * offers a predicate is <em>skipped</em>, leaving a hole that nothing fills in afterwards.
         * </p>
         *
         * <p>
         * Note that in StructureLib 1.4.42 the concrete-stack methods are themselves default methods that
         * delegate to {@code take(Predicate, boolean, int)}. Only because this is a dynamic proxy — which
         * intercepts default methods too, so their bodies never run — can the two halves answer differently at
         * all. That asymmetry is exactly why a survival result is treated as possibly incomplete, and why
         * {@link MultiblockConstructionDriver} never prefers one over a {@code construct} result. The construct
         * path does not "cover" the skipped elements: it is a different, complete build that replaces the
         * survival attempt entirely.
         * </p>
         */
        Object createCreativeItemSource() {
            InvocationHandler handler = new InvocationHandler() {

                @Override
                public Object invoke(Object proxy, Method method, Object[] arguments) {
                    String name = method.getName();
                    Class<?>[] parameters = method.getParameterTypes();
                    if ("take".equals(name)) return Collections.emptyMap();
                    if ("takeOne".equals(name) && parameters.length == 2 && parameters[0] == ItemStack.class) {
                        return Boolean.TRUE;
                    }
                    if ("takeAll".equals(name) && parameters.length == 2 && parameters[0] == ItemStack.class) {
                        return Boolean.TRUE;
                    }
                    if ("takeOne".equals(name)) return null;
                    if ("takeAll".equals(name)) return Boolean.FALSE;
                    if ("equals".equals(name) && arguments != null && arguments.length == 1) {
                        return Boolean.valueOf(proxy == arguments[0]);
                    }
                    if ("hashCode".equals(name)) return Integer.valueOf(System.identityHashCode(proxy));
                    if ("toString".equals(name)) return "WikiShot creative structure item source";
                    return defaultReturn(method.getReturnType());
                }
            };
            return Proxy.newProxyInstance(
                GtMultiblockAccess.class.getClassLoader(),
                new Class<?>[] { itemSourceType },
                handler);
        }

        private static Object defaultReturn(Class<?> type) {
            if (!type.isPrimitive() || type == void.class) return null;
            if (type == boolean.class) return Boolean.FALSE;
            if (type == long.class) return Long.valueOf(0L);
            if (type == double.class) return Double.valueOf(0.0D);
            if (type == float.class) return Float.valueOf(0.0F);
            return Integer.valueOf(0);
        }

        private static Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, false, GtMultiblockAccess.class.getClassLoader());
        }

        private static Object staticField(Class<?> owner, String name)
            throws NoSuchFieldException, IllegalAccessException {
            Field field = owner.getField(name);
            return field.get(null);
        }
    }

    /** Unwraps the real cause of a reflective call so callers log what the mod threw, not the wrapper. */
    static Throwable unwrap(Throwable failure) {
        return failure instanceof InvocationTargetException && failure.getCause() != null ? failure.getCause()
            : failure;
    }
}
