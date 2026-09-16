package dev.wikishot.client.selection;

import net.minecraft.client.Minecraft;

/** Sends the authoritative anchor grant request to the integrated server. */
public final class SelectionAnchorGrant {

    private SelectionAnchorGrant() {}

    public static boolean request() {
        if (Minecraft.getMinecraft().thePlayer == null) return false;
        Minecraft.getMinecraft().thePlayer.sendChatMessage("/wikishotanchor");
        return true;
    }
}
