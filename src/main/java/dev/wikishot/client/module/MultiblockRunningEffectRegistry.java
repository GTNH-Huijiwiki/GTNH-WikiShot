package dev.wikishot.client.module;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The small, explicit table of machines that have a verified native running effect.
 *
 * <p>
 * Keyed by controller implementation class. That is deliberate, and it is the only key that works:
 * </p>
 *
 * <ul>
 * <li>a GregTech meta id is a slot number other mods write into during load, so it is not an identity;</li>
 * <li>a localized name depends on the client language, and matching on one would make the feature appear and
 * disappear with the language setting;</li>
 * <li>the experimental lab's subject ids describe a lab subject, not a machine, and the formal catalog must not
 * be made to depend on a module that exists to be retired.</li>
 * </ul>
 *
 * <p>
 * The table stays small on purpose. An effect belongs here only once its native activation path has been read out
 * of the shipped jar and reproduced — which machines those are is recorded in
 * {@code docs/archive/2026-09-16-gt-multiblock-integrated-effects.md}. A machine that is not in this table simply
 * has no running-effect switch, which is the correct answer for the overwhelming majority of multiblocks: they
 * have no native running visual at all.
 * </p>
 *
 * <p>
 * Nothing in the GUI consults this table. It is read by {@link GtMultiblockParameterStore}, to decide whether to
 * publish the switch, and by {@link MultiblockConstructionDriver}, to install the effect; the GUI only ever sees
 * a parameter like any other.
 * </p>
 */
final class MultiblockRunningEffectRegistry {

    private static volatile Map<String, MultiblockRunningEffect> byController;

    private MultiblockRunningEffectRegistry() {}

    /** The effect registered for this machine, or {@code null} when it has none. Never builds anything. */
    static MultiblockRunningEffect find(GtMultiblockEntry entry) {
        if (entry == null || entry.implementationClass == null) return null;
        return all().get(entry.implementationClass);
    }

    private static Map<String, MultiblockRunningEffect> all() {
        Map<String, MultiblockRunningEffect> current = byController;
        if (current != null) return current;
        synchronized (MultiblockRunningEffectRegistry.class) {
            if (byController == null) {
                Map<String, MultiblockRunningEffect> indexed = new LinkedHashMap<>();
                register(indexed, new SpaceElevatorRunningEffect());
                register(indexed, new NanoForgeRunningEffect());
                register(indexed, new ForgeOfGodsRunningEffect());
                for (MultiblockRunningEffect effect : RenderBlockRunningEffect.all()) register(indexed, effect);
                byController = Collections.unmodifiableMap(indexed);
            }
            return byController;
        }
    }

    private static void register(Map<String, MultiblockRunningEffect> indexed, MultiblockRunningEffect effect) {
        MultiblockRunningEffect previous = indexed.put(effect.controllerClassName(), effect);
        if (previous != null) {
            throw new IllegalStateException(
                "Two running effects claim " + effect
                    .controllerClassName() + ": " + previous.id() + " and " + effect.id());
        }
    }
}
