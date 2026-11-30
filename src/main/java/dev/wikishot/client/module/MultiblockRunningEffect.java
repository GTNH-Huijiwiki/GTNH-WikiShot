package dev.wikishot.client.module;

/**
 * Turns one already-built multiblock structure into its running state.
 *
 * <p>
 * An effect never builds a scene: it is the difference between a stopped machine and a running one. The question
 * "show me this machine's effect and nothing else" was the right one while the only thing in doubt was whether a
 * native {@code TileEntitySpecialRenderer} could reach the offscreen framebuffer at all; it is the wrong question
 * for a user who picked a machine, because they want the machine, running.
 * </p>
 *
 * <p>
 * So an effect never builds a scene. {@link MultiblockConstructionDriver} has already constructed the real
 * structure in the isolated preview world by the time this runs, and the effect only applies the difference
 * between a stopped machine and a running one, in place, before anything is frozen:
 * </p>
 *
 * <ul>
 * <li>place or activate the native effect carrier, if the structure did not already contain it;</li>
 * <li>apply the state the running machine would have, through the carrier's own NBT contract;</li>
 * <li>remove the structure blocks the running machine replaces with air, using the machine's own structure
 * pieces — never a bounding box, a colour guess or a hand-written coordinate table;</li>
 * <li>declare a finite framing box, because the carriers that matter here either report an infinite render
 * bounding box or one large enough to shrink the machine to a dot.</li>
 * </ul>
 *
 * <p>
 * Everything an effect knows about a mod is reached by name through {@link GtNativeEffectAccess}, so a pack
 * without the mod produces an unavailable effect and a normal stopped-machine preview rather than a failure.
 * </p>
 */
interface MultiblockRunningEffect {

    /** Stable identity, used in logs and in the module's own diagnostics. Never shown to the user. */
    String id();

    /**
     * The controller class this effect belongs to.
     *
     * <p>
     * Matching is by implementation class rather than by machine id or localized name: the class is the one
     * identity that is stable across pack languages and registry renumbering.
     * </p>
     */
    String controllerClassName();

    /** The native {@code TileEntitySpecialRenderer} that will draw the result, for logs and error messages. */
    String rendererClassName();

    /** Whether the structure of this variant has the effect at all; some machines only gain it at higher tiers. */
    default boolean supports(int triggerStackSize) {
        return true;
    }

    /** Why this effect cannot run on this client, or {@code null} when it can. Must be cheap and must not throw. */
    String unavailableReason();

    /**
     * Applies the running state to the structure the driver has already built.
     *
     * <p>
     * Implementations set {@link MultiblockEffectInstallation#stage(String)} before each step so a failure names
     * the step it happened in, and call {@link MultiblockEffectInstallation#noteCompatibilityAdapter(String)}
     * whenever they had to reproduce a native code path rather than call it.
     * </p>
     */
    void install(MultiblockEffectInstallation installation) throws Exception;
}
