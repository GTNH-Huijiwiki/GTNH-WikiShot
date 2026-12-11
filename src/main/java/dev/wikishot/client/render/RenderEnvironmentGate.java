package dev.wikishot.client.render;

import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import dev.wikishot.WikiShot;

/** Angelica-only render-thread and framebuffer preflight shared by previews and exports. */
public final class RenderEnvironmentGate {

    private RenderEnvironmentGate() {}

    public static void validate(Minecraft minecraft, String runId, String channel, int width, int height) {
        validate(minecraft, runId, channel, width, height, true);
    }

    public static void validate(Minecraft minecraft, String runId, String channel, int width, int height,
        boolean logEnvironment) {
        ModContainer angelica = Loader.instance()
            .getIndexedModList()
            .get("angelica");
        if (angelica == null) throw new IllegalStateException("Angelica is required by the WikiShot render pipeline");
        if (!minecraft.func_152345_ab()) {
            throw new IllegalStateException("Rendering must execute on the Minecraft render thread");
        }
        if (!Display.isCreated()) throw new IllegalStateException("The display and OpenGL context are not available");
        if (!OpenGlHelper.isFramebufferEnabled()) {
            throw new IllegalStateException("Angelica framebuffer support is unavailable or disabled");
        }
        if (IrisApi.getInstance()
            .isRenderingShadowPass()) {
            throw new IllegalStateException("Rendering cannot run during the Iris shadow pass");
        }
        if (IrisApi.getInstance()
            .isShaderPackInUse()) {
            throw new IllegalStateException("Disable the active shader pack before running WikiShot");
        }

        int maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        if (width > maxTextureSize || height > maxTextureSize) {
            throw new IllegalStateException(
                "Requested render size " + width + 'x' + height + " exceeds GL_MAX_TEXTURE_SIZE=" + maxTextureSize);
        }
        int preexistingGlError = GL11.glGetError();
        if (logEnvironment || preexistingGlError != GL11.GL_NO_ERROR) WikiShot.LOG.info(
            "[{}:{}] Environment: angelica={}, shaderPack=false, framebuffer=true, size={}x{}, "
                + "GL_MAX_TEXTURE_SIZE={}, preexistingGlError=0x{}",
            channel,
            runId,
            angelica.getVersion(),
            width,
            height,
            maxTextureSize,
            Integer.toHexString(preexistingGlError));
    }
}
