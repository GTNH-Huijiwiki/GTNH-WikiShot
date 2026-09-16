package dev.wikishot.client.module;

/**
 * One subject of the multiblock effect lab: what it is, whether the host pack can produce it, and how.
 *
 * <p>
 * A provider owns the mod-specific knowledge and nothing else. It never draws: it prepares native state inside a
 * {@link PreviewActivationHarness} and hands back a {@link BlockScene}, which the shared renderer draws through
 * the mod's own {@code TileEntitySpecialRenderer}. That split is what keeps GregTech, TecTech and
 * GTNH-Intergalactic knowledge out of the render layer entirely.
 * </p>
 */
interface MultiblockEffectProvider {

    MultiblockEffectDescriptor descriptor();

    /**
     * Why this subject cannot be produced on the running client, or {@code null} when it can.
     *
     * <p>
     * Checked before the subject is offered and again before it is opened. It must be cheap, must not throw and
     * must not build anything: a missing mod is a normal state for a tool that ships without hard dependencies,
     * not an error.
     * </p>
     */
    String unavailableReason();

    /**
     * Brings the native effect carrier into existence inside the harness and returns the scene to draw.
     *
     * <p>
     * Implementations set {@link PreviewActivationHarness#stage(String)} before each step so a failure reports
     * where it happened, and call {@link PreviewActivationHarness#noteCompatibilityAdapter(String)} whenever they
     * had to reach past a mod's ordinary public surface.
     * </p>
     */
    BlockScene buildScene(PreviewActivationHarness harness) throws Exception;
}
