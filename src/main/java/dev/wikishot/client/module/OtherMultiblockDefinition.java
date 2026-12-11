package dev.wikishot.client.module;

import java.util.List;
import java.util.Map;

import net.minecraft.world.World;

import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.selection.BlockPosition;

/**
 * Contract for one non-GregTech multiblock structure rendered by {@link OtherMultiblockModule}.
 *
 * <p>
 * Each definition checks whether its mod(s) are loaded at runtime, exposes its own optional parameters (such as
 * activated vs. unactivated or layout presets), and populates an isolated {@link MultiblockPreviewWorld} with real
 * blocks and TileEntities so {@link RegionRenderSession} renders the structure with native block renderers and TESRs.
 * </p>
 */
interface OtherMultiblockDefinition {

    /** Stable subject id, e.g. {@code thaumcraft/infernal_furnace}. */
    String subjectId();

    /** Mod id prefix shown in the subject list and search metadata. */
    String modId();

    /** English display name. */
    String englishName();

    /** Simplified Chinese display name. */
    String chineseName();

    /** Primary implementation class name shown in the debug drawer. */
    String implementationClass();

    /** Extra search aliases (mod short names, block names, wiki titles). */
    List<String> searchAliases();

    /** Search tags. */
    List<String> tags();

    /** True when the required mod(s) and blocks for this structure are present on the client. */
    boolean isAvailable();

    /** Adjustable parameters for this structure; may be empty. */
    List<SubjectParameter> parameters();

    /**
     * Populates {@code world} around {@code origin} according to {@code parameterValues}.
     *
     * <p>
     * Implementations may invoke verified side-effect-free mod conversion helpers (such as Thaumcraft's
     * {@code replaceArcaneFurnace} or {@code replaceInfusionAltar}) inside this isolated world.
     * </p>
     */
    void build(World world, BlockPosition origin, Map<String, String> parameterValues, List<String> debugLines);

    /**
     * Optional cleanup invoked after TileEntity NBT has been frozen into the immutable scene, for example removing a
     * synthetic node entry from a mod's static location table.
     */
    default void cleanupAfterFreeze() {}

    /** Whether a picture of this build may show movement, so that an export looks for it and writes an animation. */
    default boolean showsRunning(Map<String, String> parameterValues) {
        return true;
    }
}
