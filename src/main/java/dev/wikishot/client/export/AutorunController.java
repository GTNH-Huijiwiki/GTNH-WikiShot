package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.WikiShot;
import dev.wikishot.client.command.BatchSubjectSelection;
import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
import dev.wikishot.client.gui.contract.SubjectParameters;
import dev.wikishot.client.module.WikiShotModules;

/**
 * Runs one {@link AutorunJob} without anyone at the keyboard: opens a world, queues the job's exports on the shared
 * batch queue, waits for it to drain and optionally closes the game. The usual batch report is the run's result.
 *
 * <p>
 * Only registered when the JVM property {@value #JOB_PROPERTY} names a job file, so a normal game is unaffected.
 * </p>
 */
public final class AutorunController {

    public static final String JOB_PROPERTY = "wikishot.autorun";

    /** Client ticks to sit on the first menu, so resource reloading and other mods' first-screen work finish. */
    private static final int MENU_SETTLE_TICKS = 100;
    /** Client ticks after the player exists, so chunks, renderers and late registrations are in place. */
    private static final int WORLD_SETTLE_TICKS = 200;
    private static final int QUIT_DELAY_TICKS = 40;

    private enum Phase {
        MENU,
        ENTERING_WORLD,
        EXPORTING,
        FINISHED
    }

    private final AutorunJob job;
    private Phase phase = Phase.MENU;
    private int ticks;
    private int rejectedEntries;

    private AutorunController(AutorunJob job) {
        this.job = job;
    }

    /** The controller for the configured job, or {@code null} when none is configured or it cannot be read. */
    public static AutorunController fromSystemProperty() {
        String path = System.getProperty(JOB_PROPERTY, "")
            .trim();
        if (path.isEmpty()) return null;
        try {
            AutorunJob job = AutorunJob.read(new File(path));
            WikiShot.LOG.info("Autorun armed: job={}, world={}, quit={}", path, job.world(), job.quit());
            return new AutorunController(job);
        } catch (IOException failure) {
            WikiShot.LOG.error("Autorun disabled: cannot read job file {}", path, failure);
            return null;
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || phase == Phase.FINISHED) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        switch (phase) {
            case MENU -> {
                if (minecraft.currentScreen == null || ++ticks < MENU_SETTLE_TICKS) return;
                openWorld(minecraft);
            }
            case ENTERING_WORLD -> {
                if (minecraft.theWorld == null || minecraft.thePlayer == null) return;
                if (++ticks < WORLD_SETTLE_TICKS) return;
                startExports(minecraft);
            }
            case EXPORTING -> {
                if (BatchExportController.INSTANCE.isRunning()) {
                    ticks = 0;
                    return;
                }
                if (++ticks < QUIT_DELAY_TICKS) return;
                finish(
                    minecraft,
                    "succeeded=" + BatchExportController.INSTANCE.succeededCount()
                        + ", failed="
                        + BatchExportController.INSTANCE.failedCount()
                        + ", rejectedEntries="
                        + rejectedEntries);
            }
            default -> {}
        }
    }

    private void openWorld(Minecraft minecraft) {
        ticks = 0;
        phase = Phase.ENTERING_WORLD;
        // An unattended client is usually unfocused, and pausing would stop the integrated server mid-run.
        minecraft.gameSettings.pauseOnLostFocus = false;
        if (minecraft.theWorld != null) return;
        String world = job.world();
        // Settings are only applied when the save does not exist yet.
        WorldSettings settings = new WorldSettings(0L, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT);
        settings.enableCommands();
        WikiShot.LOG.info("Autorun opening world: {}", world);
        minecraft.launchIntegratedServer(world, world, settings);
    }

    private void startExports(Minecraft minecraft) {
        ticks = 0;
        phase = Phase.EXPORTING;
        try {
            for (String moduleId : job.catalogs()) writeCatalog(minecraft, requireModule(moduleId));
        } catch (IOException | RuntimeException failure) {
            WikiShot.LOG.error("Autorun catalog dump failed", failure);
        }
        BatchExportController queue = BatchExportController.INSTANCE;
        queue.configureExports(job.animations(), job.cache());
        for (AutorunJob.Entry entry : job.exports()) {
            // A bad entry costs only itself: the rest of an unattended run is still worth having.
            try {
                enqueue(queue, requireModule(entry.module()), entry);
            } catch (RuntimeException failure) {
                rejectedEntries++;
                WikiShot.LOG.error("Autorun export entry rejected: module={}", entry.module(), failure);
            }
        }
        if (!queue.start()) WikiShot.LOG.warn("Autorun queued nothing to export");
    }

    static void enqueue(BatchExportController queue, RenderModule module, AutorunJob.Entry entry) {
        List<ExportFormat> formats = BatchSubjectSelection.formats(module, entry.format());
        List<RenderSubjectDescriptor> subjects = BatchSubjectSelection
            .select(module.snapshotSubjects().entries, entry.selection());
        if (subjects.isEmpty()) throw new IllegalArgumentException("Selection matched no subjects");
        CameraInteractionState camera = camera(module.defaultCamera(), entry);
        OutputSettings output = new OutputSettings(
            entry.size(),
            entry.size(),
            BackgroundSettings.transparent(),
            entry.fastStructureWebp());
        List<BatchExportJob.Entry> planned = new ArrayList<>();
        for (RenderSubjectDescriptor subject : subjects) {
            Map<String, String> parameters = parameters(module, subject.id, entry.parameters());
            for (ExportFormat each : formats) {
                ExportRequest request = new ExportRequest(
                    module.descriptor().id,
                    subject.id,
                    camera,
                    output,
                    parameters,
                    each).withFileSuffix(entry.suffix());
                for (ExportRequest variant : request.variants(module)) {
                    planned.add(new BatchExportJob.Entry(variant, subject.displayName()));
                }
            }
        }
        queue.enqueueAll(planned, BatchExportJob.Source.COMMAND);
    }

    /**
     * A subject's parameters with the entry's own on top. Checked here because a build quietly falls back to the
     * default for a value it cannot use, which would export a different structure under an ordinary name.
     */
    private static Map<String, String> parameters(RenderModule module, String subjectId, Map<String, String> wanted) {
        if (wanted.isEmpty()) {
            return module.subjectParameters(subjectId)
                .values();
        }
        module.prepareSubject(subjectId);
        SubjectParameters current = module.subjectParameters(subjectId);
        Map<String, String> merged = new LinkedHashMap<>(current.values());
        for (Map.Entry<String, String> override : wanted.entrySet()) {
            SubjectParameter definition = current.definition(override.getKey());
            if (definition == null || !definition.isLegal(override.getValue())) {
                throw new IllegalArgumentException(
                    subjectId + " does not take "
                        + override.getKey()
                        + "="
                        + override.getValue()
                        + (definition == null ? " (no such parameter)"
                            : " (values: " + allowedValues(definition) + ")"));
            }
            merged.put(override.getKey(), override.getValue());
        }
        return merged;
    }

    private static String allowedValues(SubjectParameter definition) {
        if (definition.kind == SubjectParameter.Kind.BOOLEAN) return "true, false";
        if (definition.kind == SubjectParameter.Kind.INTEGER) return definition.minimum + ".." + definition.maximum;
        List<String> options = new ArrayList<>();
        for (SubjectParameterOption option : definition.options) options.add(option.value);
        return options.toString();
    }

    private static CameraInteractionState camera(CameraInteractionState defaults, AutorunJob.Entry entry) {
        return new CameraInteractionState(
            defaults.projection,
            entry.azimuth() == null ? defaults.azimuth : entry.azimuth(),
            entry.elevation() == null ? defaults.elevation : entry.elevation(),
            defaults.roll,
            entry.scale() == null ? defaults.orthographicScale : entry.scale(),
            defaults.perspectiveDistanceScale,
            defaults.fieldOfView,
            defaults.targetOffsetX,
            defaults.targetOffsetY,
            defaults.targetOffsetZ);
    }

    private static RenderModule requireModule(String moduleId) {
        RenderModule module = WikiShotModules.registry()
            .find(moduleId);
        if (module == null) throw new IllegalArgumentException("Unknown module: " + moduleId);
        return module;
    }

    private static void writeCatalog(Minecraft minecraft, RenderModule module) throws IOException {
        JsonArray subjects = new JsonArray();
        for (RenderSubjectDescriptor subject : module.snapshotSubjects().entries) {
            JsonObject row = new JsonObject();
            row.addProperty("id", subject.id);
            row.addProperty("name", subject.displayName());
            row.addProperty("englishName", subject.englishName);
            row.addProperty("chineseName", subject.chineseName);
            row.addProperty("modId", subject.modId);
            row.addProperty("fileStem", module.exportFileStem(subject.id));
            String itemKey = module.subjectItemKey(subject.id);
            if (itemKey != null) row.addProperty("itemKey", itemKey);
            subjects.add(row);
        }
        File directory = new File(minecraft.mcDataDir, "wikishot/catalogs");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create " + directory.getAbsolutePath());
        }
        File output = new File(directory, module.descriptor().id + ".json");
        try (Writer writer = new OutputStreamWriter(Files.newOutputStream(output.toPath()), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting()
                .create()
                .toJson(subjects, writer);
        }
        WikiShot.LOG.info("Autorun catalog written: {} ({} subjects)", output.getAbsolutePath(), subjects.size());
    }

    private void finish(Minecraft minecraft, String summary) {
        phase = Phase.FINISHED;
        WikiShot.LOG.info("Autorun complete: {}", summary);
        if (job.quit()) minecraft.shutdown();
    }
}
