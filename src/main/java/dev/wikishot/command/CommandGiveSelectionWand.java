package dev.wikishot.command;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import dev.wikishot.item.WikiShotItems;

/** Permission-free integrated-server endpoint shared by the client command and the future GUI button. */
public final class CommandGiveSelectionWand extends CommandBase {

    @Override
    public String getCommandName() {
        return "wikishotwand";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/wikishotwand";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] arguments) {
        if (!(sender instanceof EntityPlayer)) {
            sender.addChatMessage(new ChatComponentTranslation("message.wikishot.wand.player_only"));
            return;
        }
        EntityPlayer player = (EntityPlayer) sender;
        if (player.inventory.hasItem(WikiShotItems.selectionWand)) {
            player.addChatMessage(new ChatComponentTranslation("message.wikishot.wand.already_have"));
            return;
        }
        ItemStack wand = new ItemStack(WikiShotItems.selectionWand);
        if (!player.inventory.addItemStackToInventory(wand)) player.entityDropItem(wand, 0.0F);
        player.inventoryContainer.detectAndSendChanges();
        player.addChatMessage(new ChatComponentTranslation("message.wikishot.wand.given"));
    }
}
