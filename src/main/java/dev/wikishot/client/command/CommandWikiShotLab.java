package dev.wikishot.client.command;

import java.util.Collections;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

import dev.wikishot.client.gui.WikiShotGuiController;
import dev.wikishot.client.selection.SelectionAnchorGrant;
import dev.wikishot.client.selection.SelectionWandGrant;
import dev.wikishot.client.validation.EntityPortraitRequest;
import dev.wikishot.client.validation.EntityValidationController;
import dev.wikishot.client.validation.ValidationRenderController;

@SuppressWarnings({ "rawtypes", "unchecked" })
public final class CommandWikiShotLab extends CommandBase {

    @Override
    public String getCommandName() {
        return "wikishotlab";
    }

    @Override
    public List getCommandAliases() {
        return Collections.singletonList("wiki");
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/wikishotlab <gui|wand|anchor|validate|entity ...|batch ...>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] arguments) {
        if (arguments.length == 0 || (arguments.length == 1 && "validate".equalsIgnoreCase(arguments[0]))) {
            ValidationRenderController.EnqueueResult result = ValidationRenderController.INSTANCE.enqueue(sender);
            sender.addChatMessage(new ChatComponentText(result.message));
            return;
        }
        if (arguments.length == 1 && "gui".equalsIgnoreCase(arguments[0])) {
            WikiShotGuiController.requestOpen();
            return;
        }
        if (arguments.length == 1 && "wand".equalsIgnoreCase(arguments[0])) {
            if (!SelectionWandGrant.request()) {
                sender.addChatMessage(new ChatComponentText("WikiShot: enter a world before requesting a wand"));
            }
            return;
        }
        if (arguments.length == 1 && "anchor".equalsIgnoreCase(arguments[0])) {
            if (!SelectionAnchorGrant.request()) {
                sender.addChatMessage(new ChatComponentText("WikiShot: enter a world before requesting anchors"));
            }
            return;
        }
        if ("batch".equalsIgnoreCase(arguments[0])) {
            BatchCommandHandler.process(sender, java.util.Arrays.copyOfRange(arguments, 1, arguments.length));
            return;
        }
        if (arguments.length <= 5 && "entity".equalsIgnoreCase(arguments[0])) {
            String entityId = arguments.length >= 2 ? arguments[1] : EntityValidationController.DEFAULT_ENTITY_ID;
            try {
                float azimuth = arguments.length >= 3 ? Float.parseFloat(arguments[2])
                    : EntityPortraitRequest.DEFAULT_AZIMUTH;
                float elevation = arguments.length >= 4 ? Float.parseFloat(arguments[3])
                    : EntityPortraitRequest.DEFAULT_ELEVATION;
                double padding = arguments.length >= 5 ? Double.parseDouble(arguments[4])
                    : EntityPortraitRequest.DEFAULT_PADDING;
                EntityPortraitRequest request = EntityPortraitRequest.automatic(entityId, azimuth, elevation, padding);
                EntityValidationController.EnqueueResult result = EntityValidationController.INSTANCE
                    .enqueue(sender, request);
                sender.addChatMessage(new ChatComponentText(result.message));
            } catch (IllegalArgumentException exception) {
                sender.addChatMessage(
                    new ChatComponentText("WikiShot: invalid camera parameter: " + exception.getMessage()));
            }
            return;
        }
        sender.addChatMessage(new ChatComponentText("Usage: " + getCommandUsage(sender)));
    }

    @Override
    public List addTabCompletionOptions(ICommandSender sender, String[] arguments) {
        if (arguments.length == 1) {
            return getListOfStringsMatchingLastWord(arguments, "gui", "wand", "anchor", "validate", "entity", "batch");
        }
        if (arguments.length == 2 && "entity".equalsIgnoreCase(arguments[0])) {
            return getListOfStringsMatchingLastWord(arguments, EntityValidationController.DEFAULT_ENTITY_ID);
        }
        if (arguments.length == 2 && "batch".equalsIgnoreCase(arguments[0])) {
            return getListOfStringsMatchingLastWord(
                arguments,
                "add",
                "dump",
                "export",
                "list",
                "remove",
                "clear",
                "run",
                "stop",
                "retry");
        }
        if (arguments.length == 3 && "batch".equalsIgnoreCase(arguments[0]) && "add".equalsIgnoreCase(arguments[1])) {
            return getListOfStringsMatchingLastWord(arguments, EntityValidationController.DEFAULT_ENTITY_ID);
        }
        if (arguments.length == 3 && "batch".equalsIgnoreCase(arguments[0]) && "dump".equalsIgnoreCase(arguments[1])) {
            return getListOfStringsMatchingLastWord(arguments, "all", "mod", "search");
        }
        return Collections.emptyList();
    }
}
