package dev.wikishot.client.selection;

import net.minecraft.client.Minecraft;

/** Sends the authoritative wand grant request to the integrated server. */
public final class SelectionWandGrant {

    private SelectionWandGrant() {}

    public static boolean request() {
        if (Minecraft.getMinecraft().thePlayer == null) return false;
        Minecraft.getMinecraft().thePlayer.sendChatMessage("/wikishotwand");
        return true;
    }
}
