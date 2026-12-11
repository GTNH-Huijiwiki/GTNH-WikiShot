package dev.wikishot.client.export;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.function.Function;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.module.WikiShotModules;

/** Process-wide queue owned by the client thread. Exactly one job is executed per render tick. */
public final class BatchExportController {

    public static final BatchExportController INSTANCE = new BatchExportController(
        id -> WikiShotModules.registry()
            .find(id));
    /** Room for a picture of every registered GregTech multiblock in both of its hatch builds, and its scene. */
    public static final int MAX_JOBS = 2048;

    private final List<BatchExportJob> jobs = new ArrayList<>();
    private final Function<String, RenderModule> findModule;
    private ExportService exportService;
    private long nextJobId = 1L;
    private long batchSequence;
    private boolean running;
    private String activeBatchId = "";
    private Date activeBatchStartedAt;
    private List<BatchExportJob> activeBatchJobs = new ArrayList<>();

    BatchExportController(Function<String, RenderModule> findModule) {
        this.findModule = findModule;
    }

    private ExportService exportService() {
        if (exportService == null) exportService = new ExportService(Minecraft.getMinecraft());
        return exportService;
    }

    /** See {@link ExportService#configure}; applies to the jobs the queue runs from now on. */
    public void configureExports(boolean animations, boolean reuse) {
        exportService().configure(animations, reuse);
    }

    public BatchExportJob enqueue(ExportRequest request, String displayName, BatchExportJob.Source source) {
        return enqueueAll(Collections.singletonList(new BatchExportJob.Entry(request, displayName)), source).get(0);
    }

    /** Assigns IDs and appends a whole user action after every entry and the total capacity have been checked. */
    public List<BatchExportJob> enqueueAll(List<BatchExportJob.Entry> entries, BatchExportJob.Source source) {
        if (entries == null || source == null)
            throw new IllegalArgumentException("Batch entries and source are required");
        int remaining = MAX_JOBS - jobs.size();
        if (entries.size() > remaining) {
            throw new IllegalStateException(
                "Batch needs " + entries.size() + " free queue slots, but only " + remaining + " remain");
        }
        List<BatchExportJob> accepted = new ArrayList<>(entries.size());
        for (BatchExportJob.Entry entry : entries) {
            if (entry == null) throw new IllegalArgumentException("Batch entry is required");
            RenderModule module = findModule.apply(entry.request.moduleId);
            accepted.add(new BatchExportJob(nextJobId + accepted.size(), entry, source, module));
        }
        jobs.addAll(accepted);
        if (running) activeBatchJobs.addAll(accepted);
        nextJobId += accepted.size();
        for (BatchExportJob job : accepted) {
            WikiShot.LOG.info(
                "Batch job queued: job={}, source={}, module={}, subject={}, size={}x{}, queueSize={}",
                job.id,
                source,
                job.request.moduleId,
                job.request.subjectId,
                job.request.output.width,
                job.request.output.height,
                jobs.size());
        }
        return accepted;
    }

    public List<BatchExportJob> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(jobs));
    }

    public boolean start() {
        if (running || waitingCount() == 0) return false;
        running = true;
        activeBatchId = "batch-" + ++batchSequence;
        activeBatchStartedAt = new Date();
        activeBatchJobs = waitingJobs();
        WikiShot.LOG.info(
            "Batch export started: batch={}, waiting={}, queueSize={}",
            activeBatchId,
            waitingCount(),
            jobs.size());
        return true;
    }

    public boolean stop() {
        if (!running) return false;
        running = false;
        WikiShot.LOG.info("Batch export stopped before next job: batch={}, waiting={}", activeBatchId, waitingCount());
        writeReport("stopped");
        return true;
    }

    public int retryFailed() {
        int changed = 0;
        for (BatchExportJob job : jobs) {
            if (job.state() == BatchExportJob.State.FAILED) {
                job.retry();
                if (running && !activeBatchJobs.contains(job)) activeBatchJobs.add(job);
                changed++;
            }
        }
        return changed;
    }

    public int clearCompleted() {
        int before = jobs.size();
        jobs.removeIf(job -> job.state() == BatchExportJob.State.SUCCEEDED);
        return before - jobs.size();
    }

    public boolean clearAll() {
        if (running) return false;
        jobs.clear();
        if (exportService != null) exportService.clearCalibrationCache();
        return true;
    }

    public boolean remove(int oneBasedIndex) {
        int index = oneBasedIndex - 1;
        if (index < 0 || index >= jobs.size()) return false;
        BatchExportJob job = jobs.get(index);
        if (job.state() == BatchExportJob.State.RUNNING) return false;
        jobs.remove(index);
        activeBatchJobs.remove(job);
        return true;
    }

    public boolean move(int oneBasedIndex, int delta) {
        int index = oneBasedIndex - 1;
        int destination = index + delta;
        if (index < 0 || index >= jobs.size() || destination < 0 || destination >= jobs.size()) return false;
        BatchExportJob job = jobs.get(index);
        if (job.state() == BatchExportJob.State.RUNNING) return false;
        jobs.remove(index);
        jobs.add(destination, job);
        return true;
    }

    public boolean isRunning() {
        return running;
    }

    public int size() {
        return jobs.size();
    }

    public int waitingCount() {
        return count(BatchExportJob.State.WAITING);
    }

    public int succeededCount() {
        return count(BatchExportJob.State.SUCCEEDED);
    }

    public int failedCount() {
        return count(BatchExportJob.State.FAILED);
    }

    public String activeBatchId() {
        return activeBatchId;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !running) return;
        if (Minecraft.getMinecraft().theWorld == null) {
            running = false;
            WikiShot.LOG.warn(
                "Batch export paused because no world is loaded: batch={}, waiting={}",
                activeBatchId,
                waitingCount());
            writeReport("paused-no-world");
            return;
        }
        BatchExportJob job = nextWaiting();
        if (job == null) {
            finishBatch();
            return;
        }
        job.running();
        RenderModule module = findModule.apply(job.request.moduleId);
        ExportResult result;
        if (module == null) {
            result = ExportResult.failure("Module is not available: " + job.request.moduleId, 0L);
        } else {
            result = exportService()
                .export(module, job.renderRequest(), "batch-export", activeBatchId + "-job-" + job.id);
        }
        job.complete(result);
        // The dump index lists pictures; a structure scene is not one of its rows.
        if (job.state() == BatchExportJob.State.SUCCEEDED && job.dumpIndexEntry && job.request.format.isImage())
            writeDumpIndex(job);
        WikiShot.LOG.info(
            "Batch job finished: batch={}, job={}, state={}, remaining={}, message={}",
            activeBatchId,
            job.id,
            job.state(),
            waitingCount(),
            result.message);
        if (waitingCount() == 0) finishBatch();
    }

    private int count(BatchExportJob.State state) {
        int count = 0;
        for (BatchExportJob job : jobs) {
            if (job.state() == state) count++;
        }
        return count;
    }

    private BatchExportJob nextWaiting() {
        for (BatchExportJob job : jobs) {
            if (job.state() == BatchExportJob.State.WAITING) return job;
        }
        return null;
    }

    private List<BatchExportJob> waitingJobs() {
        List<BatchExportJob> result = new ArrayList<>();
        for (BatchExportJob job : jobs) {
            if (job.state() == BatchExportJob.State.WAITING) result.add(job);
        }
        return result;
    }

    private void finishBatch() {
        running = false;
        WikiShot.LOG.info(
            "Batch export complete: batch={}, succeeded={}, failed={}, queueSize={}",
            activeBatchId,
            succeededCount(),
            failedCount(),
            jobs.size());
        writeReport("completed");
        sendChat("WikiShot batch complete: " + succeededCount() + " succeeded, " + failedCount() + " failed.");
    }

    private void writeReport(String outcome) {
        if (activeBatchStartedAt == null) return;
        if (activeBatchJobs.isEmpty()) {
            activeBatchStartedAt = null;
            clearActiveBatchJobs();
            return;
        }
        try {
            java.io.File report = BatchReportWriter.write(
                Minecraft.getMinecraft().mcDataDir,
                activeBatchId,
                outcome,
                activeBatchStartedAt,
                new Date(),
                activeBatchJobs);
            WikiShot.LOG.info("Batch report written: batch={}, outcome={}, path={}", activeBatchId, outcome, report);
        } catch (java.io.IOException failure) {
            WikiShot.LOG.error("Cannot write batch report: batch={}, outcome={}", activeBatchId, outcome, failure);
        } finally {
            activeBatchStartedAt = null;
            clearActiveBatchJobs();
        }
    }

    private static void writeDumpIndex(BatchExportJob job) {
        try {
            java.io.File index = EntityDumpIndexWriter.append(job);
            WikiShot.LOG.info(
                "Entity dump index row written: subject={}, class={}, english={}, chinese={}, png={}, index={}",
                job.request.subjectId,
                job.implementationClass,
                job.englishName,
                job.chineseName,
                job.output()
                    .getName(),
                index.getAbsolutePath());
        } catch (java.io.IOException failure) {
            WikiShot.LOG.error(
                "Cannot append entity dump index: batch={}, job={}, subject={}, output={}",
                INSTANCE.activeBatchId,
                job.id,
                job.request.subjectId,
                job.output(),
                failure);
        }
    }

    private void clearActiveBatchJobs() {
        activeBatchJobs = new ArrayList<>();
    }

    private static void sendChat(String message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) minecraft.thePlayer.addChatMessage(new ChatComponentText(message));
    }
}
