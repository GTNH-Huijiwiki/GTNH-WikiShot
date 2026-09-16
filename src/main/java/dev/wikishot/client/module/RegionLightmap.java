package dev.wikishot.client.module;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;

import org.lwjgl.opengl.GL11;

/** Lazily allocated session-owned lightmap for deterministic region lighting profiles. */
final class RegionLightmap implements AutoCloseable {

    private final RegionLightingProfile profile;
    private DynamicTexture texture;

    RegionLightmap(RegionLightingProfile profile) {
        this.profile = profile;
    }

    void bindIfCustom() {
        if (profile.nativeLightmap) return;
        OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        ensureTexture();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture.getGlTextureId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
    }

    @Override
    public void close() {
        if (texture == null) return;
        texture.deleteGlTexture();
        texture = null;
    }

    private void ensureTexture() {
        if (texture != null) return;
        texture = new DynamicTexture(16, 16);
        int[] colors = texture.getTextureData();
        for (int sky = 0; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                colors[sky * 16 + block] = profile.lightmapColor(sky, block);
            }
        }
        texture.updateDynamicTexture();
    }
}
