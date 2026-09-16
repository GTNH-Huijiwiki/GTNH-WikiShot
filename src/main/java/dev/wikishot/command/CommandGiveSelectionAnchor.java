package dev.wikishot.command;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import dev.wikishot.block.WikiShotBlocks;

/**
 * Permission-free integrated-server endpoint that grants a small stack of selection anchors.
 *
 * <p>
 * Deliberately modelled on {@link CommandGiveSelectionWand}: the client never builds a {@code /give} string, so the
 * item identity, the stack size and the inventory placement all stay server-authoritative.
 * </p>
 */
public final class CommandGiveSelectionAnchor extends CommandBase {

    /** Enough for two corners with spares, small enough that spam cannot fill an inventory. */
    private static final int GRANT_SIZE = 8;

    @Override
    public String getCommandName() {
        return "wikishotanchor";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/wikishotanchor";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] arguments) {
        if (!(sender instanceof EntityPlayer)) {
            sender.addChatMessage(new ChatComponentTranslation("message.wikishot.anchor.player_only"));
            return;
        }
        EntityPlayer player = (EntityPlayer) sender;
        ItemStack anchors = new ItemStack(WikiShotBlocks.selectionAnchor, GRANT_SIZE);
        if (!player.inventory.addItemStackToInventory(anchors)) player.entityDropItem(anchors, 0.0F);
        player.inventoryContainer.detectAndSendChanges();
        player.addChatMessage(new ChatComponentTranslation("message.wikishot.anchor.given", GRANT_SIZE));
    }
}
