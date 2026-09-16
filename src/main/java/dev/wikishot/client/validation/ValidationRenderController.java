package dev.wikishot.client.validation;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.util.ChatComponentText;

import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.WikiShot;

public final class ValidationRenderController {

    public static final ValidationRenderController INSTANCE = new ValidationRenderController();

    private final AtomicBoolean queued = new AtomicBoolean();
    private volatile String requestedBy = "unknown";

    private ValidationRenderController() {}

    public EnqueueResult enqueue(net.minecraft.command.ICommandSender sender) {
        if (!queued.compareAndSet(false, true)) {
            return new EnqueueResult(false, "WikiShot: a validation run is already queued.");
        }
        requestedBy = sender.getCommandSenderName();
        WikiShot.LOG.info(
            "Validation request queued: requestedBy={}, sceneBlocks=5, views=4, size={}x{}",
            requestedBy,
            ValidationSceneRenderer.WIDTH,
            ValidationSceneRenderer.HEIGHT);
        return new EnqueueResult(true, "WikiShot: validation queued; four PNG files will be rendered at frame end.");
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !queued.compareAndSet(true, false)) return;
        runValidation();
    }

    private void runValidation() {
        Minecraft minecraft = Minecraft.getMinecraft();
        String runId = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        long started = System.nanoTime();
        try {
            validateEnvironment(minecraft, runId);
            File outputDirectory = new File(minecraft.mcDataDir, "wikishot/validation/" + runId);
            WikiShot.LOG.info(
                "[validation:{}] BEGIN requestedBy={}, thread={}({}), output={}",
                runId,
                requestedBy,
                Thread.currentThread()
                    .getName(),
                Thread.currentThread()
                    .getId(),
                outputDirectory.getAbsolutePath());

            List<ValidationSceneRenderer.ViewResult> results = new ValidationSceneRenderer(minecraft)
                .renderAll(outputDirectory, runId);
            if (results.size() != ValidationView.values().length) {
                throw new IllegalStateException("Expected four view results, got " + results.size());
            }

            WikiShot.LOG.info(
                "[validation:{}] PASS files={}, elapsedMs={}, output={}",
                runId,
                results.size(),
                millis(System.nanoTime() - started),
                outputDirectory.getAbsolutePath());
            sendChat("WikiShot validation PASS: 4/4 PNG files written to " + outputDirectory.getAbsolutePath());
        } catch (VirtualMachineError fatal) {
            WikiShot.LOG.fatal("[validation:{}] JVM-level failure; validation cannot recover", runId, fatal);
            throw fatal;
        } catch (Throwable failure) {
            WikiShot.LOG.error(
                "[validation:{}] FAIL requestedBy={}, elapsedMs={}",
                runId,
                requestedBy,
                millis(System.nanoTime() - started),
                failure);
            sendChat(
                "WikiShot validation FAIL: " + failure.getClass()
                    .getSimpleName() + ": " + failure.getMessage());
        }
    }

    private static void validateEnvironment(Minecraft minecraft, String runId) {
        ModContainer angelica = Loader.instance()
            .getIndexedModList()
            .get("angelica");
        if (angelica == null) {
            throw new IllegalStateException("Angelica is required by the WikiShot validation pipeline");
        }
        if (!minecraft.func_152345_ab()) {
            throw new IllegalStateException("Validation must execute on the Minecraft render thread");
        }
        if (!Display.isCreated()) {
            throw new IllegalStateException("The display and OpenGL context have not been created");
        }
        if (!OpenGlHelper.isFramebufferEnabled()) {
            throw new IllegalStateException("Angelica framebuffer support is unavailable or disabled");
        }
        if (IrisApi.getInstance()
            .isRenderingShadowPass()) {
            throw new IllegalStateException("Validation cannot run during the Iris shadow pass");
        }
        if (IrisApi.getInstance()
            .isShaderPackInUse()) {
            throw new IllegalStateException("Disable the active shader pack before running WikiShot validation");
        }

        int maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        if (ValidationSceneRenderer.WIDTH > maxTextureSize || ValidationSceneRenderer.HEIGHT > maxTextureSize) {
            throw new IllegalStateException("Requested validation size exceeds GL_MAX_TEXTURE_SIZE=" + maxTextureSize);
        }
        int preexistingGlError = GL11.glGetError();
        WikiShot.LOG.info(
            "[validation:{}] Environment: angelica={}, shaderPack=false, framebuffer=true, "
                + "GL_MAX_TEXTURE_SIZE={}, preexistingGlError=0x{}",
            runId,
            angelica.getVersion(),
            maxTextureSize,
            Integer.toHexString(preexistingGlError));
    }

    private static void sendChat(String message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) {
            minecraft.thePlayer.addChatMessage(new ChatComponentText(message));
        }
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0D);
    }

    public static final class EnqueueResult {

        public final boolean accepted;
        public final String message;

        private EnqueueResult(boolean accepted, String message) {
            this.accepted = accepted;
            this.message = message;
        }
    }
}
