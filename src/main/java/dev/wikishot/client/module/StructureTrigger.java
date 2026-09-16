package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/**
 * The trick that reveals which StructureLib channels a machine actually reads.
 *
 * <p>
 * A trigger carries two independent structure inputs. Its {@code stackSize} is the universal one every
 * {@code IConstructable} receives, and its {@code channels} NBT compound carries named tiers — glass, coil,
 * solenoid and so on. Setting them is StructureLib's own job and goes through
 * {@code ChannelDataAccessor.setChannelData}; this class only concerns itself with finding out which names a
 * machine cares about. {@code ChannelDataAccessor.getChannelData(stack, channel)} reads
 * {@code stackTagCompound.getCompoundTag("channels").getInteger(channel)} and, when the channel is absent, falls
 * back to {@code stack.stackSize}. That fallback is why the stack size behaves as a default tier for everything.
 * </p>
 *
 * <p>
 * The interesting part is discovery. There is no public API that answers "which channels does this machine use":
 * the names only appear as string literals inside each structure element. But
 * {@code getCompoundTag} hands back the <em>stored</em> compound rather than a copy, and neither
 * {@code hasKey} nor {@code getInteger} is final — so putting an observing subclass in the {@code channels} slot
 * makes a single real {@code construct} run report exactly which channels it asked about. No combinatorial
 * probing, no reflection into StructureLib's internals, and no guessing: the machine tells us by asking.
 * </p>
 */
final class StructureTrigger {

    /** The NBT key {@code ChannelDataAccessor} keeps channel tiers under. */
    static final String CHANNEL_COMPOUND = "channels";
    /** Ceiling on recorded names, so a misbehaving element cannot grow the set without limit. */
    private static final int MAX_OBSERVED_CHANNELS = 64;

    private StructureTrigger() {}

    /** A trigger that records every channel name the structure asks about while it builds. */
    static Observed observing(Item hologram, int triggerStackSize) {
        ObservingChannels channels = new ObservingChannels();
        ItemStack stack = new ItemStack(hologram);
        stack.stackSize = Math.max(1, triggerStackSize);
        NBTTagCompound root = new NBTTagCompound();
        root.setTag(CHANNEL_COMPOUND, channels);
        stack.setTagCompound(root);
        return new Observed(stack, channels);
    }

    static final class Observed {

        final ItemStack trigger;
        private final ObservingChannels channels;

        private Observed(ItemStack trigger, ObservingChannels channels) {
            this.trigger = trigger;
            this.channels = channels;
        }

        /** Channel names in the order the structure first asked for them. */
        Set<String> observedChannels() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(channels.observed));
        }
    }

    /**
     * Records reads without changing any answer.
     *
     * <p>
     * Both overrides delegate straight to the superclass, so an instrumented build produces exactly the same
     * structure an ordinary one would. The compound is empty, so every channel reads back as absent and the
     * machine falls through to the stack size — which is the state a first, unconfigured build should see.
     * </p>
     */
    private static final class ObservingChannels extends NBTTagCompound {

        private final Set<String> observed = new LinkedHashSet<>();

        @Override
        public boolean hasKey(String key, int type) {
            record(key);
            return super.hasKey(key, type);
        }

        @Override
        public int getInteger(String key) {
            record(key);
            return super.getInteger(key);
        }

        private void record(String key) {
            if (key == null || key.isEmpty()) return;
            // Bounded: a misbehaving element that asks about generated names cannot grow this without limit.
            if (observed.size() < MAX_OBSERVED_CHANNELS) observed.add(key);
        }
    }
}
