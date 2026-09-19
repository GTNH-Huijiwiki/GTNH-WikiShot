package dev.wikishot.client.module;

import java.lang.reflect.Field;

import net.minecraftforge.client.ForgeHooksClient;

import dev.wikishot.WikiShot;

/** Keeps Forge's ordinary and world-render pass markers in sync for an offscreen region render. */
final class RegionForgeRenderPass {

    private static final Field WORLD_RENDER_PASS = findWorldRenderPass();
    private static boolean warnedUnavailable;

    static void set(int pass) {
        ForgeHooksClient.setRenderPass(pass);
        setWorldRenderPass(pass);
    }

    static void restore(int renderPass, int worldRenderPass) {
        ForgeHooksClient.setRenderPass(renderPass);
        setWorldRenderPass(worldRenderPass);
    }

    private static Field findWorldRenderPass() {
        try {
            Field field = ForgeHooksClient.class.getDeclaredField("worldRenderPass");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            WikiShot.LOG.warn(
                "Could not access Forge's world render pass marker; renderers that inspect getWorldRenderPass() "
                    + "may emit no geometry",
                failure);
            return null;
        }
    }

    private static void setWorldRenderPass(int pass) {
        if (WORLD_RENDER_PASS == null) return;
        try {
            WORLD_RENDER_PASS.setInt(null, pass);
        } catch (IllegalAccessException | RuntimeException failure) {
            if (warnedUnavailable) return;
            warnedUnavailable = true;
            WikiShot.LOG.warn(
                "Could not update Forge's world render pass marker; renderers that inspect getWorldRenderPass() "
                    + "may emit no geometry",
                failure);
        }
    }

    private RegionForgeRenderPass() {}
}
