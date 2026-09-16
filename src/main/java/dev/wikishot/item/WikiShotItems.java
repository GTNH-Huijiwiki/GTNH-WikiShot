package dev.wikishot.item;

import net.minecraft.item.Item;

import cpw.mods.fml.common.registry.GameRegistry;
import dev.wikishot.WikiShot;

public final class WikiShotItems {

    public static final Item selectionWand = new ItemSelectionWand();
    private static boolean registered;

    private WikiShotItems() {}

    public static void register() {
        if (registered) return;
        GameRegistry.registerItem(selectionWand, "selection_wand");
        registered = true;
        WikiShot.LOG.info("Registered WikiShot item: selection_wand");
    }
}
