package dev.wikishot.client.gui;

import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.TextureStitchEvent;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.client.module.WikiShotModules;

public final class WikiShotGuiController {

    public static final WikiShotGuiController INSTANCE = new WikiShotGuiController();
    public static final KeyBinding OPEN_GUI = new KeyBinding(
        "key.wikishot.open_gui",
        Keyboard.KEY_NONE,
        "key.categories.wikishot");
    private final AtomicBoolean queuedOpen = new AtomicBoolean();
    private long atlasRevision;

    @SubscribeEvent
    public void onTextureStitch(TextureStitchEvent.Post event) {
        atlasRevision++;
    }

    long atlasRevision() {
        return atlasRevision;
    }

    private WikiShotGuiController() {}

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        if (OPEN_GUI.isPressed() && Minecraft.getMinecraft().currentScreen == null) requestOpen();
    }

    /**
     * Defers the screen change until the end of the client tick. Chat closes its current screen after
     * dispatching a command, so opening the GUI directly from the command handler would immediately be
     * overwritten by that close.
     */
    public static void requestOpen() {
        INSTANCE.queuedOpen.set(true);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && queuedOpen.compareAndSet(true, false)) {
            openGuiNow();
        }
    }

    private static void openGuiNow() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!(minecraft.currentScreen instanceof GuiWikiShot)) {
            minecraft.displayGuiScreen(new GuiWikiShot(WikiShotModules.registry()));
        }
    }
}
