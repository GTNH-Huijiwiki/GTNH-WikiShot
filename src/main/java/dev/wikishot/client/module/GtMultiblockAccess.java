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
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.oredict.OreDictionary;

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
    static final String GT_STRUCTURE_CHANNELS = "gregtech.common.misc.GTStructureChannels";
    static final String BR_CREATIVE_ITEM_SOURCE = "blockrenderer6343.api.utils.CreativeItemSource";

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
        /** BlockRenderer6343's NEI item resolver; optional, so the formal module still degrades without BR. */
        private final Object neiCreativeItemSource;
        /** The official GregTech hatch-selection channel NEI sets to tier 1 before every preview build. */
        private final String neiHatchChannel;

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
            this.neiCreativeItemSource = null;
            this.neiHatchChannel = null;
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
            this.neiCreativeItemSource = parts.get("neiCreativeItemSource");
            this.neiHatchChannel = (String) parts.get("neiHatchChannel");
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
                Class<?> gtStructureChannels = type(GT_STRUCTURE_CHANNELS);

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
                Object hatchChannel = staticField(gtStructureChannels, "HATCH");
                Object hatchName = gtStructureChannels.getMethod("get")
                    .invoke(hatchChannel);
                if (!(hatchName instanceof String) || ((String) hatchName).isEmpty()) {
                    return new Resolved("GTStructureChannels.HATCH.get() did not return a channel name");
                }
                parts.put("neiHatchChannel", hatchName);
                // Optional by design. When present this is the exact IItemSource NEI uses for
                // ISurvivalConstructable previews, including predicate-only structure elements.
                try {
                    Object neiSource = staticField(type(BR_CREATIVE_ITEM_SOURCE), "instance");
                    if (itemSource.isInstance(neiSource)) parts.put("neiCreativeItemSource", neiSource);
                } catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException | RuntimeException
                    | LinkageError unavailable) {
                    // BlockRenderer6343 remains optional; callers retain the construct-first compatibility path.
                }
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

        boolean hasNeiCreativeItemSource() {
            return neiCreativeItemSource != null && neiHatchChannel != null;
        }

        /** Takes GregTech's hatch request off a trigger, whoever put it there. */
        void removeHatchChannel(ItemStack trigger) throws ReflectiveOperationException {
            if (neiHatchChannel == null) {
                throw new ReflectiveOperationException("GregTech's hatch channel was not resolved");
            }
            unsetChannelData(trigger, neiHatchChannel);
        }

        /** Mirrors GTGuiMultiblockHandler.placeMultiblock before it invokes survivalConstruct. */
        void applyNeiPreviewDefaults(ItemStack trigger) throws ReflectiveOperationException {
            setChannelData(trigger, neiHatchChannel, 1);
        }

        /**
         * A creative {@code IItemSource} built as a dynamic proxy, because WikiShot cannot implement a
         * StructureLib interface it does not compile against.
         *
         * <p>
         * With BlockRenderer6343 present, the proxy delegates the complete contract to the exact creative source
         * used by NEI, while observing calls for diagnostics. That source resolves predicate-only elements from
         * NEI's item list. Without BR, the proxy answers concrete {@code takeOne}/{@code takeAll} requests with
         * "yes" and refuses predicates: safe, but potentially incomplete.
         * </p>
         *
         * <p>
         * Note that in StructureLib 1.4.42 the concrete-stack methods are themselves default methods that
         * delegate to {@code take(Predicate, boolean, int)}. Only because this is a dynamic proxy — which
         * intercepts default methods too, so their bodies never run — can the two halves answer differently at
         * all. That fallback asymmetry is why the driver only makes survival authoritative when BR's complete
         * source is available. The construct path does not "cover" skipped elements: it is a different build,
         * not a second phase to overlay with survival output.
         * </p>
         */
        Object createCreativeItemSource(Object controller, StructureBuildDiagnostics diagnostics) {
            final Object delegate = unusedCopy(neiCreativeItemSource);
            final boolean oakOnly = controller != null && ANY_WOOD_CONTROLLER.equals(
                controller.getClass()
                    .getName());
            InvocationHandler handler = new InvocationHandler() {

                @Override
                public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
                    String name = method.getName();
                    Class<?>[] parameters = method.getParameterTypes();
                    if ("equals".equals(name) && arguments != null && arguments.length == 1) {
                        return Boolean.valueOf(proxy == arguments[0]);
                    }
                    if ("hashCode".equals(name)) return Integer.valueOf(System.identityHashCode(proxy));
                    if ("toString".equals(name)) {
                        return delegate == null ? "WikiShot creative structure item source"
                            : "WikiShot diagnostic wrapper around BlockRenderer6343 CreativeItemSource";
                    }
                    if (oakOnly && "takeOne".equals(name)
                        && arguments != null
                        && arguments.length == 2
                        && arguments[0] instanceof ItemStack
                        && isWoodOtherThanOak((ItemStack) arguments[0])) {
                        // The walk goes on to the next candidate until it reaches oak.
                        return Boolean.FALSE;
                    }
                    if (delegate != null) {
                        boolean concrete = ("takeOne".equals(name) || "takeAll".equals(name)) && parameters.length == 2
                            && parameters[0] == ItemStack.class;
                        record(diagnostics, concrete, concrete ? arguments : null);
                        try {
                            return method.invoke(delegate, arguments);
                        } catch (InvocationTargetException failure) {
                            throw failure.getCause() == null ? failure : failure.getCause();
                        }
                    }
                    if ("take".equals(name)) {
                        record(diagnostics, false, null);
                        return Collections.emptyMap();
                    }
                    if ("takeOne".equals(name) && parameters.length == 2 && parameters[0] == ItemStack.class) {
                        record(diagnostics, true, arguments);
                        return Boolean.TRUE;
                    }
                    if ("takeAll".equals(name) && parameters.length == 2 && parameters[0] == ItemStack.class) {
                        record(diagnostics, true, arguments);
                        return Boolean.TRUE;
                    }
                    if ("takeOne".equals(name)) {
                        record(diagnostics, false, null);
                        return null;
                    }
                    if ("takeAll".equals(name)) {
                        record(diagnostics, false, null);
                        return Boolean.FALSE;
                    }
                    return defaultReturn(method.getReturnType());
                }
            };
            return Proxy.newProxyInstance(
                GtMultiblockAccess.class.getClassLoader(),
                new Class<?>[] { itemSourceType },
                handler);
        }

        /**
         * The Extreme Industrial Apiary, whose walls take any planks and any wooden slab. StructureLib asks for those
         * one candidate at a time and places the first one granted, and GregTech lists them in the order of a hash map,
         * so the wood would differ from one run of the game to the next.
         */
        private static final String ANY_WOOD_CONTROLLER = "kubatech.tileentity.gregtech.multiblock.MTEMegaIndustrialApiary";

        private static boolean isWoodOtherThanOak(ItemStack stack) {
            Item item = stack.getItem();
            if (item == null) return false;
            boolean oak = stack.getItemDamage() == 0
                && (item == Item.getItemFromBlock(Blocks.planks) || item == Item.getItemFromBlock(Blocks.wooden_slab));
            if (oak) return false;
            for (int id : OreDictionary.getOreIDs(stack)) {
                String name = OreDictionary.getOreName(id);
                if ("plankWood".equals(name) || "slabWood".equals(name)) return true;
            }
            return false;
        }

        /**
         * BlockRenderer6343's source with nothing taken from it yet.
         *
         * <p>
         * The shared instance remembers every item it has handed out and offers those first the next time, so the
         * hatch a position gets would depend on which machines were built before this one. A source of its own for
         * each build makes the structure depend on the machine alone. The shared instance stands in if one cannot be
         * made.
         * </p>
         *
         * <p>
         * Where a position takes any of several items, the first one handed out is NEI's first match, and it keeps
         * being offered for the rest of that build. A few would then look unlike the machine as players build it, so
         * the ordinary choice is put in front: see {@link #offerFirst}.
         * </p>
         */
        private static Object unusedCopy(Object shared) {
            if (shared == null) return null;
            try {
                Object copy = shared.getClass()
                    .getConstructor()
                    .newInstance();
                offerFirst(copy);
                return copy;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                logOnce(
                    "item-source-copy",
                    "BlockRenderer6343 item source cannot be copied; hatch positions may depend on export order");
                return shared;
            }
        }

        /**
         * Puts the items every build should prefer on the source's own list of items to offer before any other. Each
         * is only given where a structure accepts it: the data access hatch itself, where its subclass, the optical
         * data
         * connector, would otherwise fill every position (the data bank).
         */
        @SuppressWarnings("unchecked")
        private static void offerFirst(Object source) {
            try {
                Field field = source.getClass()
                    .getDeclaredField("tempItemList");
                field.setAccessible(true);
                Map<Object, Object> offered = (Map<Object, Object>) field.get(source);
                ItemStack dataAccess = gtItem("Hatch_DataAccess_EV");
                offered.put(dataAccess, dataAccess);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                logOnce(
                    "item-source-defaults",
                    "Preferred structure items could not be set; data hatches follow NEI's order: {}",
                    unavailable.toString());
            }
        }

        /** One item of GregTech's {@code ItemList}. */
        private static ItemStack gtItem(String name) throws ReflectiveOperationException {
            Object constant = staticField(type("gregtech.api.enums.ItemList"), name);
            return (ItemStack) constant.getClass()
                .getMethod("get", long.class, Object[].class)
                .invoke(constant, Long.valueOf(1L), new Object[0]);
        }

        /**
         * Notes what the build just asked for, so a truncated walk says where it had got to.
         *
         * <p>
         * Answering is the job; this only writes it down. A diagnostics sink that threw would turn a readable
         * build into a failed one, so it cannot.
         * </p>
         */
        private static void record(StructureBuildDiagnostics diagnostics, boolean concrete, Object[] arguments) {
            if (diagnostics == null) return;
            try {
                if (!concrete) {
                    diagnostics.recordPredicateRequest();
                    return;
                }
                Object first = arguments == null || arguments.length == 0 ? null : arguments[0];
                Object second = arguments == null || arguments.length < 2 ? null : arguments[1];
                diagnostics.recordConcreteRequest(
                    first instanceof ItemStack ? (ItemStack) first : null,
                    Boolean.TRUE.equals(second));
            } catch (RuntimeException | LinkageError unrecordable) {
                // Deliberately empty: a diagnostic must never be the reason a structure fails to build.
            }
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
    /** The class name of the hatch or bus a placed GregTech TileEntity holds, or {@code null} when it holds none. */
    static String hatchKind(net.minecraft.tileentity.TileEntity tileEntity) {
        Resolved access = resolved();
        if (access == null || !access.gregTechTileEntityType.isInstance(tileEntity)) return null;
        try {
            Object machine = access.metaTileEntityOf(tileEntity);
            if (machine == null) return null;
            for (Class<?> type = machine.getClass(); type != null; type = type.getSuperclass()) {
                if ("gregtech.api.metatileentity.implementations.MTEHatch".equals(type.getName())) {
                    return machine.getClass()
                        .getSimpleName();
                }
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
            return null;
        }
    }

    static Throwable unwrap(Throwable failure) {
        return failure instanceof InvocationTargetException && failure.getCause() != null ? failure.getCause()
            : failure;
    }
}
