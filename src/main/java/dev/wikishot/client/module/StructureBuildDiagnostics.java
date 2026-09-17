package dev.wikishot.client.module;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IChatComponent;

/**
 * Bounded observations from one StructureLib survival build.
 *
 * <h2>Why this exists</h2>
 *
 * <p>
 * StructureLib and GregTech can explain a survival build through the actor's chat, while the item source exposes
 * what kinds of requests were made. These facts are useful when a preview is incomplete, but none of them proves
 * why a walker stopped: simulation and actual-take calls are not a transaction identifier and must not be
 * relabelled as successful or failed placements.
 * </p>
 *
 * <p>
 * Nothing in the existing logs distinguishes that from a structure that was never meant to be larger. The
 * information exists — StructureLib routes its explanations through the actor's chat, and GregTech's hatch
 * elements send one saying which machine part could not be found — but {@link MultiblockPreviewPlayer} is a
 * silent actor and threw all of it away. This class is where it goes instead.
 * </p>
 *
 * <h2>What it is not</h2>
 *
 * <p>
 * It changes no placement decision. It is written to during a build and read once afterwards, and every entry is
 * bounded and de-duplicated so a structure that fails at a thousand positions still costs a fixed amount. If it
 * collected nothing, the build had nothing to explain.
 * </p>
 */
final class StructureBuildDiagnostics {

    /** Distinct explanations kept. A build that fails the same way everywhere is one line, not a thousand. */
    private static final int MAX_DISTINCT_MESSAGES = 16;

    private final Set<String> messages = new LinkedHashSet<>();
    private int messageCount;
    private int predicateRequests;
    private int simulatedTakes;
    private int actualTakes;
    private String lastConcreteStack;

    /** Called before a build so the summary describes that build and not the one before it. */
    void reset() {
        messages.clear();
        messageCount = 0;
        predicateRequests = 0;
        simulatedTakes = 0;
        actualTakes = 0;
        lastConcreteStack = null;
    }

    /** One of StructureLib's or GregTech's own explanations, addressed to the actor performing the build. */
    void recordChatter(IChatComponent message) {
        messageCount++;
        if (messages.size() >= MAX_DISTINCT_MESSAGES) return;
        try {
            String text = message == null ? "<null>" : message.getUnformattedText();
            if (text != null && !text.isEmpty()) messages.add(text);
        } catch (RuntimeException | LinkageError unreadable) {
            messages.add(
                "<unreadable chat component: " + unreadable.getClass()
                    .getSimpleName() + ">");
        }
    }

    /**
     * A predicate request. BR's NEI-backed source may satisfy it; the local fallback source refuses it.
     *
     * <p>
     * Counted separately from concrete-stack requests because it says whether a complete item index was needed.
     * </p>
     */
    void recordPredicateRequest() {
        predicateRequests++;
    }

    /**
     * A request the item source granted, and whether it was the simulated one or the real deduction.
     *
     * <p>
     * The counts are deliberately reported without a verdict. A difference is observable; its cause is not.
     * </p>
     */
    void recordConcreteRequest(ItemStack stack, boolean simulated) {
        String name = describe(stack);
        if (simulated) {
            simulatedTakes++;
        } else {
            actualTakes++;
        }
        lastConcreteStack = name;
    }

    boolean isEmpty() {
        return messageCount == 0 && predicateRequests == 0 && simulatedTakes == 0 && actualTakes == 0;
    }

    /**
     * One neutral observation line. It contains no inferred placement verdict.
     */
    String summary() {
        return "chatter=" + messageCount
            + ", distinct="
            + messages.size()
            + ", messages="
            + messages
            + ", simulatedTakes="
            + simulatedTakes
            + ", actualTakes="
            + actualTakes
            + ", unmatchedSimulatedTakes="
            + Math.max(0, simulatedTakes - actualTakes)
            + ", lastStack="
            + String.valueOf(lastConcreteStack)
            + ", predicateRequests="
            + predicateRequests;
    }

    /** Registry name and damage rather than the display name: no language lookup, and it cannot be null. */
    private static String describe(ItemStack stack) {
        if (stack == null) return "<null>";
        try {
            Object name = Item.itemRegistry.getNameForObject(stack.getItem());
            return String.valueOf(name) + "@" + stack.getItemDamage();
        } catch (RuntimeException | LinkageError undescribable) {
            return "<undescribable: " + undescribable.getClass()
                .getSimpleName() + ">";
        }
    }
}
