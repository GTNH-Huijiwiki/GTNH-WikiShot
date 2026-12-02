package dev.wikishot;

import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import dev.wikishot.client.command.CommandWikiShotLab;
import dev.wikishot.client.export.AutorunController;
import dev.wikishot.client.export.BatchExportController;
import dev.wikishot.client.export.RenderEnvironment;
import dev.wikishot.client.gui.WikiShotGuiController;
import dev.wikishot.client.selection.RegionSelectionLifecycle;
import dev.wikishot.client.selection.SelectionWandMouseHandler;
import dev.wikishot.client.validation.EntityValidationController;
import dev.wikishot.client.validation.ValidationRenderController;

public class ClientProxy extends CommonProxy {

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        RenderEnvironment.register();
        ClientCommandHandler.instance.registerCommand(new CommandWikiShotLab());
        ClientRegistry.registerKeyBinding(WikiShotGuiController.OPEN_GUI);
        FMLCommonHandler.instance()
            .bus()
            .register(WikiShotGuiController.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(ValidationRenderController.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(EntityValidationController.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(BatchExportController.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(RegionSelectionLifecycle.INSTANCE);
        MinecraftForge.EVENT_BUS.register(SelectionWandMouseHandler.INSTANCE);
        MinecraftForge.EVENT_BUS.register(WikiShotGuiController.INSTANCE);
        AutorunController autorun = AutorunController.fromSystemProperty();
        if (autorun != null) {
            FMLCommonHandler.instance()
                .bus()
                .register(autorun);
        }
        WikiShot.LOG.info(
            "WikiShot client registered: guiCommand=/wikishotlab gui, guiKey=unbound, "
                + "blockCommand=/wikishotlab validate, entityCommand=/wikishotlab entity [entityId], "
                + "batchCommand=/wikishotlab batch <add|list|remove|clear|run|stop|retry>, "
                + "wandCommand=/wikishotlab wand, anchorCommand=/wikishotlab anchor");
    }

}
