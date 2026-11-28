package dev.wikishot.client.module;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import net.minecraft.item.ItemStack;

import dev.wikishot.WikiShot;

/**
 * Reads the channel and tier table BlockRenderer6343 has already built for this pack, if it is there.
 *
 * <p>
 * BlockRenderer6343 scans every {@code IConstructable} in {@code GregTechAPI.METATILEENTITIES} and records, per
 * machine, which StructureLib channels it uses and how high each one goes. That is a far better answer than
 * anything WikiShot can measure: it comes from the structure definitions themselves, so it includes tiers whose
 * structures happen to be identical — a glass tier that changes nothing but the block is still a real, selectable
 * tier, and a fingerprint sweep would silently drop it.
 * </p>
 *
 * <p>
 * The dependency is strictly optional and one-directional. There is no compile-time reference, nothing forces
 * BlockRenderer6343 to load, and every failure — missing mod, changed signature, changed return type, a
 * {@link LinkageError} from a partially loaded class — resolves to "no data" and hands the caller back to
 * WikiShot's own observation fallback.
 * </p>
 *
 * <p>
 * <b>Absence is never final.</b> BlockRenderer6343 fills the table from a background {@code Thread} started in
 * {@code GTNEIMultiblockHandler}'s static initialiser, so a machine can legitimately report no data on one open
 * and full data a moment later. Callers must re-ask rather than caching the first negative answer, and nothing
 * here force-loads that handler to hurry it along.
 * </p>
 */
final class ConstructableDataAccess {

    static final String CONSTRUCTABLE_DATA_CLASS = "blockrenderer6343.client.utils.ConstructableData";

    private static volatile Resolved resolved;

    private ConstructableDataAccess() {}

    /** One machine's channel table as reported by BlockRenderer6343. */
    static final class TierData {

        /** Channel name to its maximum tier, ordered so downstream keys and summaries stay stable. */
        final Map<String, Integer> channelMaxTiers;
        /** Best-effort display name of the representative item BR associated with each channel tier. */
        final Map<String, Map<Integer, String>> channelTierLabels;
        /** False only while the optional NEI item index is unavailable and a later open should retry labels. */
        final boolean tierLabelsReady;
        final int maxTotalTier;

        private TierData(Map<String, Integer> channelMaxTiers, Map<String, Map<Integer, String>> channelTierLabels,
            boolean tierLabelsReady, int maxTotalTier) {
            this.channelMaxTiers = Collections.unmodifiableMap(new LinkedHashMap<>(channelMaxTiers));
            Map<String, Map<Integer, String>> copiedLabels = new LinkedHashMap<>();
            for (Map.Entry<String, Map<Integer, String>> entry : channelTierLabels.entrySet()) {
                copiedLabels.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            }
            this.channelTierLabels = Collections.unmodifiableMap(copiedLabels);
            this.tierLabelsReady = tierLabelsReady;
            this.maxTotalTier = maxTotalTier;
        }

        @Override
        public String toString() {
            return channelMaxTiers + " (maxTotalTier=" + maxTotalTier + ")";
        }
    }

    /**
     * Reads one machine's table.
     *
     * @param constructable the prototype from {@code GregTechAPI.METATILEENTITIES}; BlockRenderer6343 keys its
     *                      table by exactly those objects, so the same instance must be passed
     * @return the table, or {@code null} when BlockRenderer6343 is absent, incompatible, or has not scanned this
     *         machine yet — all three are ordinary states, not errors
     */
    static TierData read(Object constructable) {
        if (constructable == null) return null;
        Resolved current = resolve();
        if (current == null) return null;
        try {
            Object data = current.getTierData.invoke(null, constructable);
            if (data == null) return null;
            Object hasData = current.hasData.invoke(data);
            if (!(hasData instanceof Boolean) || !((Boolean) hasData).booleanValue()) return null;
            Object channels = current.getChannelData.invoke(data);
            if (!(channels instanceof Map)) return null;
            Object maxTotal = current.getMaxTotalTier.invoke(data);
            int maxTotalTier = maxTotal instanceof Number ? ((Number) maxTotal).intValue() : 0;
            // Copied and sorted immediately: the returned map is BlockRenderer6343's live field, and it is
            // written from the scan thread.
            Map<String, Integer> copied = new TreeMap<>();
            for (Object entry : ((Map<?, ?>) channels).entrySet()) {
                Map.Entry<?, ?> typed = (Map.Entry<?, ?>) entry;
                if (!(typed.getKey() instanceof String) || !(typed.getValue() instanceof Number)) continue;
                int tier = ((Number) typed.getValue()).intValue();
                if (tier <= 0) continue;
                copied.put((String) typed.getKey(), Integer.valueOf(tier));
            }
            TierLabels tierLabels = readTierLabels(data, current, copied.keySet());
            return new TierData(copied, tierLabels.labels, tierLabels.ready, maxTotalTier);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            GtMultiblockAccess.logOnce(
                "constructable-data-read",
                "BlockRenderer6343 tier data could not be read; falling back to WikiShot's own channel "
                    + "observation: reason={}",
                String.valueOf(GtMultiblockAccess.unwrap(failure)));
            return null;
        }
    }

    /**
     * Resolves BR's private hash-to-tier index against NEI's already-built item list.
     *
     * <p>
     * BR exposes channel maxima publicly but not the representative stacks it used to derive them. The two maps
     * read here are the exact read-only indexes backing BR's own tier tooltip. They are strictly cosmetic: a
     * missing field, an unfinished NEI item scan or any incompatible version returns no labels while the channel
     * controls continue to work with numeric values.
     * </p>
     */
    private static TierLabels readTierLabels(Object data, Resolved current, Set<String> acceptedChannels) {
        if (!current.canReadLabels()) return TierLabels.unavailable();
        try {
            if (!current.neiItemsLoaded.getBoolean(null)) return TierLabels.unavailable();
            Object tierObject = current.itemTiers.get(data);
            Object channelObject = current.itemChannels.get(data);
            Object itemsObject = current.neiItems.get(null);
            if (!(tierObject instanceof Map) || !(channelObject instanceof Map) || !(itemsObject instanceof List)) {
                return TierLabels.unavailable();
            }
            Map<?, ?> tiers = (Map<?, ?>) tierObject;
            Map<?, ?> channels = (Map<?, ?>) channelObject;
            Map<Long, List<ChannelTier>> wanted = new HashMap<>();
            for (Map.Entry<?, ?> entry : tiers.entrySet()) {
                if (!(entry.getKey() instanceof Number) || !(entry.getValue() instanceof Number)) continue;
                int tier = ((Number) entry.getValue()).intValue();
                if (tier <= 0) continue;
                Object channelValue = channels.get(entry.getKey());
                Long itemHash = Long.valueOf(((Number) entry.getKey()).longValue());
                if (channelValue instanceof String) {
                    if (acceptedChannels.contains(channelValue)) {
                        addWanted(wanted, itemHash, (String) channelValue, tier);
                    }
                } else if (channelValue instanceof Collection) {
                    for (Object element : (Collection<?>) channelValue) {
                        if (element instanceof String && acceptedChannels.contains(element)) {
                            addWanted(wanted, itemHash, (String) element, tier);
                        }
                    }
                }
            }
            if (wanted.isEmpty()) return TierLabels.ready(Collections.<String, Map<Integer, String>>emptyMap());

            // Snapshot the volatile NEI list before iterating. It is stable once loadFinished is true.
            List<?> items = new ArrayList<>((List<?>) itemsObject);
            Map<String, Map<Integer, String>> labels = new TreeMap<>();
            for (Object candidate : items) {
                if (!(candidate instanceof ItemStack)) continue;
                ItemStack stack = (ItemStack) candidate;
                if (stack.getItem() == null) continue;
                long hash = (long) stack.getItem()
                    .hashCode() * 31L + (long) stack.getItemDamage() * 31L;
                List<ChannelTier> channelTiers = wanted.get(Long.valueOf(hash));
                if (channelTiers == null) continue;
                String displayName = stack.getDisplayName();
                for (ChannelTier channelTier : channelTiers) {
                    Map<Integer, String> byTier = labels.get(channelTier.channel);
                    if (byTier == null) {
                        byTier = new TreeMap<>();
                        labels.put(channelTier.channel, byTier);
                    }
                    Integer tier = Integer.valueOf(channelTier.tier);
                    if (!byTier.containsKey(tier)) byTier.put(tier, displayName);
                }
            }
            return TierLabels.ready(labels);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            GtMultiblockAccess.logOnce(
                "constructable-data-labels",
                "BlockRenderer6343 tier item labels are unavailable; numeric channel labels remain usable: "
                    + "reason={}",
                String.valueOf(GtMultiblockAccess.unwrap(failure)));
            return TierLabels.unavailable();
        }
    }

    private static void addWanted(Map<Long, List<ChannelTier>> wanted, Long itemHash, String channel, int tier) {
        List<ChannelTier> list = wanted.get(itemHash);
        if (list == null) {
            list = new ArrayList<>(1);
            wanted.put(itemHash, list);
        }
        list.add(new ChannelTier(channel, tier));
    }

    private static final class TierLabels {

        private final Map<String, Map<Integer, String>> labels;
        private final boolean ready;

        private TierLabels(Map<String, Map<Integer, String>> labels, boolean ready) {
            this.labels = labels;
            this.ready = ready;
        }

        private static TierLabels unavailable() {
            return new TierLabels(Collections.<String, Map<Integer, String>>emptyMap(), false);
        }

        private static TierLabels ready(Map<String, Map<Integer, String>> labels) {
            return new TierLabels(labels, true);
        }
    }

    private static final class ChannelTier {

        private final String channel;
        private final int tier;

        private ChannelTier(String channel, int tier) {
            this.channel = channel;
            this.tier = tier;
        }
    }

    /** Whether the integration resolved at all; false simply means the fallback is in use. */
    static boolean available() {
        return resolve() != null;
    }

    private static Resolved resolve() {
        Resolved current = resolved;
        if (current != null) return current.usable ? current : null;
        synchronized (ConstructableDataAccess.class) {
            if (resolved == null) resolved = Resolved.create();
            return resolved.usable ? resolved : null;
        }
    }

    private static final class Resolved {

        private final boolean usable;
        private final Method getTierData;
        private final Method hasData;
        private final Method getChannelData;
        private final Method getMaxTotalTier;
        private final Field itemTiers;
        private final Field itemChannels;
        private final Field neiItems;
        private final Field neiItemsLoaded;

        private Resolved(boolean usable, Method getTierData, Method hasData, Method getChannelData,
            Method getMaxTotalTier, Field itemTiers, Field itemChannels, Field neiItems, Field neiItemsLoaded) {
            this.usable = usable;
            this.getTierData = getTierData;
            this.hasData = hasData;
            this.getChannelData = getChannelData;
            this.getMaxTotalTier = getMaxTotalTier;
            this.itemTiers = itemTiers;
            this.itemChannels = itemChannels;
            this.neiItems = neiItems;
            this.neiItemsLoaded = neiItemsLoaded;
        }

        private boolean canReadLabels() {
            return itemTiers != null && itemChannels != null && neiItems != null && neiItemsLoaded != null;
        }

        /**
         * Resolves and <em>validates</em> the four methods.
         *
         * <p>
         * Every signature is checked rather than assumed: a renamed method, a changed parameter type or a
         * different return type all disable the integration cleanly instead of throwing later, in the middle of
         * a preview, with a stack trace nobody can act on.
         * </p>
         */
        private static Resolved create() {
            GtMultiblockAccess.Resolved gregTech = GtMultiblockAccess.resolved();
            if (gregTech == null) return unusable("GregTech integration is unavailable");
            try {
                Class<?> type = Class
                    .forName(CONSTRUCTABLE_DATA_CLASS, false, ConstructableDataAccess.class.getClassLoader());
                Method getTierData = type.getMethod("getTierData", gregTech.constructableType);
                if (!Modifier.isStatic(getTierData.getModifiers()) || getTierData.getReturnType() != type) {
                    return unusable("getTierData has an unexpected shape");
                }
                Method hasData = type.getMethod("hasData");
                if (hasData.getReturnType() != boolean.class) return unusable("hasData does not return boolean");
                Method getChannelData = resolveChannelMapGetter(type);
                if (getChannelData == null) {
                    return unusable("neither getChannelMaxTierMap nor getChannelData was found");
                }
                if (!Map.class.isAssignableFrom(getChannelData.getReturnType())) {
                    return unusable(getChannelData.getName() + " does not return a Map");
                }
                Method getMaxTotalTier = type.getMethod("getMaxTotalTier");
                if (getMaxTotalTier.getReturnType() != int.class) {
                    return unusable("getMaxTotalTier does not return int");
                }
                Field itemTiers = optionalField(type, "itemTiers");
                Field itemChannels = optionalField(type, "itemChannels");
                Field neiItems = null;
                Field neiItemsLoaded = null;
                try {
                    Class<?> itemList = Class
                        .forName("codechicken.nei.ItemList", false, ConstructableDataAccess.class.getClassLoader());
                    neiItems = itemList.getField("items");
                    neiItemsLoaded = itemList.getField("loadFinished");
                } catch (ClassNotFoundException | NoSuchFieldException | RuntimeException | LinkageError ignored) {}
                WikiShot.LOG.info(
                    "BlockRenderer6343 channel data integration enabled: module={}, class={}, getter={}",
                    GtMultiblockModule.ID,
                    CONSTRUCTABLE_DATA_CLASS,
                    getChannelData.getName());
                return new Resolved(
                    true,
                    getTierData,
                    hasData,
                    getChannelData,
                    getMaxTotalTier,
                    itemTiers,
                    itemChannels,
                    neiItems,
                    neiItemsLoaded);
            } catch (ClassNotFoundException absent) {
                return unusable("BlockRenderer6343 is not installed");
            } catch (NoSuchMethodException | RuntimeException | LinkageError failure) {
                return unusable(
                    failure.getClass()
                        .getSimpleName() + ": "
                        + failure.getMessage());
            }
        }

        private static Method resolveChannelMapGetter(Class<?> type) {
            try {
                return type.getMethod("getChannelMaxTierMap");
            } catch (NoSuchMethodException ignored) {
                try {
                    return type.getMethod("getChannelData");
                } catch (NoSuchMethodException absent) {
                    return null;
                }
            }
        }

        private static Field optionalField(Class<?> owner, String name) {
            try {
                Field field = owner.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException | SecurityException failure) {
                return null;
            }
        }

        private static Resolved unusable(String reason) {
            WikiShot.LOG.info(
                "BlockRenderer6343 channel data unavailable, using WikiShot's own channel observation: "
                    + "module={}, reason={}",
                GtMultiblockModule.ID,
                reason);
            return new Resolved(false, null, null, null, null, null, null, null, null);
        }
    }
}
