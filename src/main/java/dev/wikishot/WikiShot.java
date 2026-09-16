package dev.wikishot;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import dev.wikishot.command.CommandGiveSelectionAnchor;
import dev.wikishot.command.CommandGiveSelectionWand;

@Mod(
    modid = WikiShot.MODID,
    version = Tags.VERSION,
    name = WikiShot.NAME,
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:angelica@[2.2.10,)")
public class WikiShot {

    public static final String MODID = "wikishot";
    public static final String NAME = "WikiShot";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @SidedProxy(clientSide = "dev.wikishot.ClientProxy", serverSide = "dev.wikishot.CommonProxy")
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandGiveSelectionWand());
        event.registerServerCommand(new CommandGiveSelectionAnchor());
    }
}
