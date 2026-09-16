package dev.wikishot.client.selection;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.client.event.MouseEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import dev.wikishot.item.WikiShotItems;
import dev.wikishot.selection.BlockPosition;
import dev.wikishot.selection.RegionSelectionService;
import dev.wikishot.selection.SelectionUpdate;

/** Captures the initial client left-click, which 1.7.10 does not expose as a client PlayerInteractEvent. */
public final class SelectionWandMouseHandler {

    public static final SelectionWandMouseHandler INSTANCE = new SelectionWandMouseHandler();

    private SelectionWandMouseHandler() {}

    @SubscribeEvent
    public void onMouse(MouseEvent event) {
        if (event.button != 0 || !event.buttonstate) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.currentScreen != null || minecraft.thePlayer == null || minecraft.theWorld == null) return;
        ItemStack held = minecraft.thePlayer.getHeldItem();
        if (held == null || held.getItem() != WikiShotItems.selectionWand) return;
        MovingObjectPosition hit = minecraft.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;

        SelectionUpdate update = RegionSelectionService.INSTANCE
            .setFirst(minecraft.theWorld.provider.dimensionId, new BlockPosition(hit.blockX, hit.blockY, hit.blockZ));
        minecraft.thePlayer
            .addChatMessage(new ChatComponentTranslation(update.translationKey, update.translationArguments));
        // Deliberately do not cancel. The server-side PlayerInteractEvent rejects harvesting and returns the
        // authoritative block state, matching WorldEdit-style left-click behavior.
    }
}
