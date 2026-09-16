package dev.wikishot.selection;

import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import dev.wikishot.item.WikiShotItems;

/** Converts wand block clicks into selection points while suppressing normal block actions. */
public final class SelectionWandInteractionHandler {

    public static final SelectionWandInteractionHandler INSTANCE = new SelectionWandInteractionHandler();

    private SelectionWandInteractionHandler() {}

    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.LEFT_CLICK_BLOCK
            && event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        ItemStack held = event.entityPlayer.getHeldItem();
        if (held == null || held.getItem() != WikiShotItems.selectionWand) return;

        event.setCanceled(true);
        event.useBlock = Event.Result.DENY;
        event.useItem = Event.Result.DENY;
        if (!event.world.isRemote) return;

        int dimension = event.world.provider.dimensionId;
        BlockPosition position = new BlockPosition(event.x, event.y, event.z);
        SelectionUpdate update = event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK
            ? RegionSelectionService.INSTANCE.setFirst(dimension, position)
            : RegionSelectionService.INSTANCE.setSecond(dimension, position);
        event.entityPlayer
            .addChatMessage(new ChatComponentTranslation(update.translationKey, update.translationArguments));
    }
}
