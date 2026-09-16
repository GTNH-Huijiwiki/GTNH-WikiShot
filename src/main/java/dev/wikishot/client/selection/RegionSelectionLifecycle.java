package dev.wikishot.client.selection;

import net.minecraft.client.Minecraft;
import net.minecraft.world.World;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.selection.RegionSelectionService;

/** Invalidates client-only selection coordinates whenever the active World object or dimension changes. */
public final class RegionSelectionLifecycle {

    public static final RegionSelectionLifecycle INSTANCE = new RegionSelectionLifecycle();

    private World observedWorld;
    private Integer observedDimension;

    private RegionSelectionLifecycle() {}

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        World currentWorld = Minecraft.getMinecraft().theWorld;
        Integer currentDimension = currentWorld == null ? null : currentWorld.provider.dimensionId;
        boolean worldChanged = currentWorld != observedWorld;
        boolean dimensionChanged = observedDimension != null && !observedDimension.equals(currentDimension);
        if ((worldChanged || dimensionChanged) && observedWorld != null) {
            RegionSelectionService.INSTANCE.clear(worldChanged ? "world-changed" : "dimension-changed");
        }
        observedWorld = currentWorld;
        observedDimension = currentDimension;
    }
}
