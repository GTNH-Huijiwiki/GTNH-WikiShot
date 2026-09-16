package dev.wikishot.block;

import net.minecraft.block.Block;

import cpw.mods.fml.common.registry.GameRegistry;
import dev.wikishot.WikiShot;

/** WikiShot block registry. */
public final class WikiShotBlocks {

    public static final Block selectionAnchor = new BlockSelectionAnchor();
    private static boolean registered;

    private WikiShotBlocks() {}

    public static void register() {
        if (registered) return;
        GameRegistry.registerBlock(selectionAnchor, "selection_anchor");
        registered = true;
        WikiShot.LOG.info("Registered WikiShot block: selection_anchor");
    }

    /**
     * The single "this is an anchor" test, shared so the two snapshot entry points cannot drift apart.
     *
     * <p>
     * {@code RegionPreflight} and {@code RegionSnapshot.capture} are two independent walks over the same cells, and
     * the user is shown the preflight numbers before the snapshot is taken. If either one recognised the anchor on
     * its own, preflight could count a cell as non-air that capture then normalised away (or the other way round),
     * and the confirmation the user clicked would describe a different selection than the one actually imported.
     * Both call this method instead.
     * </p>
     *
     * <p>
     * The anchor is a singleton, so an identity comparison is enough and no registry lookup, name comparison or
     * mod-specific interface is involved.
     * </p>
     */
    public static boolean isSelectionAnchor(Block block) {
        return block != null && block == selectionAnchor;
    }
}
