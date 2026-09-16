package dev.wikishot;

import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import dev.wikishot.block.WikiShotBlocks;
import dev.wikishot.item.WikiShotItems;
import dev.wikishot.selection.SelectionWandInteractionHandler;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        WikiShot.LOG.info("Starting {} {}", WikiShot.NAME, Tags.VERSION);
        WikiShotItems.register();
        WikiShotBlocks.register();
    }

    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(SelectionWandInteractionHandler.INSTANCE);
    }
}
