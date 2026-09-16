package dev.wikishot.client.validation;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.WikiShot;
import dev.wikishot.client.render.RenderEnvironmentGate;

public final class EntityValidationController {

    public static final EntityValidationController INSTANCE = new EntityValidationController();
    public static final String DEFAULT_ENTITY_ID = "DraconicEvolution.ChaosGuardian";

    private static final String EXPECTED_CHAOS_CLASS = "com.brandon3055.draconicevolution.common.entity.EntityChaosGuardian";
    private static final String EXPECTED_CHAOS_RENDERER = "com.brandon3055.draconicevolution.client.render.entity.RenderDragon";

    private final AtomicBoolean queued = new AtomicBoolean();
    private volatile String requestedBy = "unknown";
    private volatile EntityPortraitRequest requested = EntityPortraitRequest.automatic(DEFAULT_ENTITY_ID);

    private EntityValidationController() {}

    public EnqueueResult enqueue(net.minecraft.command.ICommandSender sender, String entityId) {
        return enqueue(sender, EntityPortraitRequest.automatic(entityId));
    }

    public EnqueueResult enqueue(net.minecraft.command.ICommandSender sender, EntityPortraitRequest request) {
        if (!queued.compareAndSet(false, true)) {
            return new EnqueueResult(false, "WikiShot: an entity render is already queued.");
        }
        requestedBy = sender.getCommandSenderName();
        requested = request;
        WikiShot.LOG.info(
            "Entity portrait queued: requestedBy={}, entityId={}, size={}x{}, azimuth={}, elevation={}, padding={}, "
                + "cameraOverride={}",
            requestedBy,
            request.entityId,
            request.width,
            request.height,
            request.azimuth,
            request.elevation,
            request.padding,
            request.cameraOverride != null);
        return new EnqueueResult(
            true,
            "WikiShot: entity portrait queued for " + request.entityId + "; PNG will be rendered at frame end.");
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !queued.compareAndSet(true, false)) return;
        runValidation();
    }

    private void runValidation() {
        Minecraft minecraft = Minecraft.getMinecraft();
        String runId = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        EntityPortraitRequest request = requested;
        String entityId = request.entityId;
        long started = System.nanoTime();
        try {
            validateEnvironment(minecraft, runId, request);
            File outputDirectory = new File(minecraft.mcDataDir, "wikishot/entity/" + runId);
            if (!outputDirectory.isDirectory() && !outputDirectory.mkdirs()) {
                throw new IllegalStateException("Cannot create output directory: " + outputDirectory.getAbsolutePath());
            }
            WikiShot.LOG.info(
                "[entity:{}] BEGIN requestedBy={}, requestedEntityId={}, thread={}({}), output={}",
                runId,
                requestedBy,
                entityId,
                Thread.currentThread()
                    .getName(),
                Thread.currentThread()
                    .getId(),
                outputDirectory.getAbsolutePath());

            EntityRegistrySnapshot registry = EntityRegistrySnapshot
                .capture(entityId, new File(outputDirectory, "entity-registry.tsv"), runId);
            validateChaosGuardianContract(entityId, registry.requested);
            EntityPortraitRenderer.Result result = new EntityPortraitRenderer(minecraft)
                .render(outputDirectory, runId, registry.requested, request);

            WikiShot.LOG.info(
                "[entity:{}] PASS entityId={}, renderer={}, elapsedMs={}, output={}",
                runId,
                registry.requested.id,
                result.rendererClass.getName(),
                millis(System.nanoTime() - started),
                result.output.getAbsolutePath());
            sendChat("WikiShot entity PASS: " + registry.requested.id + " -> " + result.output.getAbsolutePath());
        } catch (VirtualMachineError fatal) {
            WikiShot.LOG.fatal("[entity:{}] JVM-level failure; entity rendering cannot recover", runId, fatal);
            throw fatal;
        } catch (Throwable failure) {
            WikiShot.LOG.error(
                "[entity:{}] FAIL requestedBy={}, requestedEntityId={}, elapsedMs={}",
                runId,
                requestedBy,
                entityId,
                millis(System.nanoTime() - started),
                failure);
            sendChat(
                "WikiShot entity FAIL: " + failure.getClass()
                    .getSimpleName() + ": " + failure.getMessage());
        }
    }

    private static void validateEnvironment(Minecraft minecraft, String runId, EntityPortraitRequest request) {
        if (minecraft.theWorld == null || minecraft.thePlayer == null) {
            throw new IllegalStateException("Enter a world before rendering an entity portrait");
        }
        if (!Loader.isModLoaded("DraconicEvolution")) {
            throw new IllegalStateException("Draconic Evolution is required for the Chaos Guardian validation");
        }
        RenderEnvironmentGate.validate(minecraft, runId, "entity", request.width, request.height);
    }

    private static void validateChaosGuardianContract(String requestedId, EntityRegistrySnapshot.Entry entry) {
        if (!DEFAULT_ENTITY_ID.equalsIgnoreCase(requestedId)) return;
        if (!EXPECTED_CHAOS_CLASS.equals(entry.entityClass.getName())) {
            throw new IllegalStateException(
                "Chaos Guardian registry class mismatch: expected=" + EXPECTED_CHAOS_CLASS
                    + ", actual="
                    + entry.entityClass.getName());
        }
        if (!EXPECTED_CHAOS_RENDERER.equals(entry.rendererClass)) {
            throw new IllegalStateException(
                "Chaos Guardian renderer mismatch: expected=" + EXPECTED_CHAOS_RENDERER
                    + ", actual="
                    + (entry.rendererClass.isEmpty() ? "<not registered exactly>" : entry.rendererClass));
        }
        if (!entry.modded || !entry.living || !entry.hostile || !entry.boss) {
            throw new IllegalStateException(
                "Chaos Guardian classification mismatch: modded=" + entry.modded
                    + ", living="
                    + entry.living
                    + ", hostile="
                    + entry.hostile
                    + ", boss="
                    + entry.boss);
        }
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
