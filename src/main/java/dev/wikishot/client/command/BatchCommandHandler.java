package dev.wikishot.client.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

import dev.wikishot.client.export.BatchDumpService;
import dev.wikishot.client.export.BatchExportController;
import dev.wikishot.client.export.BatchExportJob;
import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectSearch;
import dev.wikishot.client.module.EntityPortraitModule;
import dev.wikishot.client.module.WikiShotModules;

final class BatchCommandHandler {

    private static final int PAGE_SIZE = 8;

    private BatchCommandHandler() {}

    static void process(ICommandSender sender, String[] arguments) {
        if (arguments.length == 0) {
            send(sender, usage());
            return;
        }
        BatchExportController queue = BatchExportController.INSTANCE;
        try {
            switch (arguments[0].toLowerCase(java.util.Locale.ROOT)) {
                case "add" -> add(sender, queue, arguments);
                case "dump" -> dump(sender, arguments);
                case "export" -> export(sender, arguments);
                case "list", "status" -> list(sender, queue, arguments);
                case "remove" -> remove(sender, queue, arguments);
                case "clear" -> send(
                    sender,
                    queue.clearAll() ? "WikiShot: batch queue cleared."
                        : "WikiShot: stop the running batch before clearing it.");
                case "run" -> send(
                    sender,
                    queue.start() ? "WikiShot: batch export started."
                        : "WikiShot: no waiting jobs, or the batch is already running.");
                case "stop" -> send(
                    sender,
                    queue.stop() ? "WikiShot: batch will not start another job." : "WikiShot: batch is not running.");
                case "retry" -> retry(sender, queue);
                default -> send(sender, usage());
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            send(sender, "WikiShot: " + failure.getMessage());
        }
    }

    static String usage() {
        return "/wiki batch <add|dump|export|list|remove|clear|run|stop|retry>";
    }

    private static void add(ICommandSender sender, BatchExportController queue, String[] arguments) {
        if (arguments.length < 2 || arguments.length > 7) {
            throw new IllegalArgumentException(
                "Usage: /wiki batch add <entityId> [azimuth] [elevation] [scale] [width] [height]");
        }
        RenderModule module = WikiShotModules.registry()
            .find(EntityPortraitModule.ID);
        RenderSubjectDescriptor subject = findSubject(module, arguments[1]);
        CameraInteractionState defaults = module.defaultCamera();
        float azimuth = arguments.length >= 3 ? Float.parseFloat(arguments[2]) : defaults.azimuth;
        float elevation = arguments.length >= 4 ? Float.parseFloat(arguments[3]) : defaults.elevation;
        double scale = arguments.length >= 5 ? Double.parseDouble(arguments[4]) : defaults.orthographicScale;
        int width = arguments.length >= 6 ? Integer.parseInt(arguments[5]) : 1024;
        int height = arguments.length >= 7 ? Integer.parseInt(arguments[6]) : width;
        CameraInteractionState camera = new CameraInteractionState(
            defaults.projection,
            azimuth,
            elevation,
            defaults.roll,
            scale,
            defaults.perspectiveDistanceScale,
            defaults.fieldOfView,
            defaults.targetOffsetX,
            defaults.targetOffsetY,
            defaults.targetOffsetZ);
        ExportRequest request = new ExportRequest(
            module.descriptor().id,
            subject.id,
            camera,
            new OutputSettings(width, height, BackgroundSettings.transparent()));
        BatchExportJob job = queue.enqueue(request, subject.displayName(), BatchExportJob.Source.COMMAND);
        send(sender, "WikiShot: queued #" + job.id + " " + subject.displayName() + " (" + queue.size() + " total).");
    }

    private static RenderSubjectDescriptor findSubject(RenderModule module, String requestedId) {
        for (RenderSubjectDescriptor subject : module.snapshotSubjects().entries) {
            if (subject.id.equalsIgnoreCase(requestedId)) return subject;
        }
        throw new IllegalArgumentException("Entity registry does not contain '" + requestedId + "'");
    }

    private static void dump(ICommandSender sender, String[] arguments) {
        if (arguments.length < 2) {
            throw new IllegalArgumentException("Usage: /wiki batch dump <all|mod <modId>|search <query...>>");
        }
        RenderModule module = WikiShotModules.registry()
            .find(EntityPortraitModule.ID);
        List<RenderSubjectDescriptor> catalog = module.snapshotSubjects().entries;
        List<RenderSubjectDescriptor> matches = new ArrayList<>();
        String scope = arguments[1].toLowerCase(java.util.Locale.ROOT);
        switch (scope) {
            case "all" -> {
                if (arguments.length != 2) throw new IllegalArgumentException("Usage: /wiki batch dump all");
                matches.addAll(catalog);
            }
            case "mod" -> {
                if (arguments.length != 3) {
                    throw new IllegalArgumentException("Usage: /wiki batch dump mod <modId>");
                }
                for (RenderSubjectDescriptor subject : catalog) {
                    if (subject.modId.equalsIgnoreCase(arguments[2])) matches.add(subject);
                }
            }
            case "search" -> {
                if (arguments.length < 3) {
                    throw new IllegalArgumentException("Usage: /wiki batch dump search <query...>");
                }
                String query = String.join(" ", Arrays.copyOfRange(arguments, 2, arguments.length));
                for (RenderSubjectDescriptor subject : catalog) {
                    if (SubjectSearch.matches(subject, query)) matches.add(subject);
                }
            }
            default -> throw new IllegalArgumentException(
                "Usage: /wiki batch dump <all|mod <modId>|search <query...>>");
        }
        if (matches.isEmpty()) throw new IllegalArgumentException("Batch dump matched no entities");
        BatchDumpService.Result result = BatchDumpService.enqueue(
            module,
            matches,
            module.defaultCamera(),
            new OutputSettings(1024, 1024, BackgroundSettings.transparent()),
            BatchExportJob.Source.COMMAND);
        send(
            sender,
            "WikiShot dump queued " + result.queued
                + " of "
                + result.matched
                + " matched entities ("
                + result.skippedDuplicates
                + " duplicate requests skipped). Run /wiki batch run to export.");
    }

    private static final String EXPORT_USAGE = "Usage: /wiki batch export <moduleId> <png|json|both> "
        + "<all|mod <modId>|id <subjectId...>|search <query...>>";

    /**
     * The module-agnostic form of {@code dump}: any module's subjects, as pictures, as Lightning scenes, or both.
     */
    private static void export(ICommandSender sender, String[] arguments) {
        if (arguments.length < 4) throw new IllegalArgumentException(EXPORT_USAGE);
        RenderModule module = WikiShotModules.registry()
            .find(arguments[1].toLowerCase(java.util.Locale.ROOT));
        if (module == null) {
            StringBuilder known = new StringBuilder();
            for (RenderModule candidate : WikiShotModules.registry()
                .modules()) {
                if (known.length() > 0) known.append(", ");
                known.append(candidate.descriptor().id);
            }
            throw new IllegalArgumentException("Unknown module '" + arguments[1] + "'; modules: " + known);
        }
        List<ExportFormat> formats = parseFormats(module, arguments[2]);
        List<RenderSubjectDescriptor> matches = BatchSubjectSelection
            .select(module.snapshotSubjects().entries, Arrays.copyOfRange(arguments, 3, arguments.length));
        if (matches.isEmpty()) throw new IllegalArgumentException("Batch export matched no subjects");
        int queued = 0;
        for (ExportFormat format : formats) {
            queued += BatchDumpService.enqueue(
                module,
                matches,
                module.defaultCamera(),
                new OutputSettings(1024, 1024, BackgroundSettings.transparent()),
                format,
                BatchExportJob.Source.COMMAND).queued;
        }
        send(
            sender,
            "WikiShot export queued " + queued
                + " jobs for "
                + matches.size()
                + " subjects. Run /wiki batch run to export.");
    }

    private static List<ExportFormat> parseFormats(RenderModule module, String requested) {
        List<ExportFormat> formats = new ArrayList<>();
        switch (requested.toLowerCase(java.util.Locale.ROOT)) {
            case "png" -> formats.add(ExportFormat.PNG);
            case "json" -> formats.add(ExportFormat.LIGHTNING_SCENE);
            case "both" -> {
                formats.add(ExportFormat.PNG);
                formats.add(ExportFormat.LIGHTNING_SCENE);
            }
            default -> throw new IllegalArgumentException(EXPORT_USAGE);
        }
        if (formats.contains(ExportFormat.LIGHTNING_SCENE) && !module.supportsStructureExport()) {
            throw new IllegalArgumentException(
                "Module '" + module.descriptor().id + "' has no block structures to write as JSON");
        }
        return formats;
    }

    private static void list(ICommandSender sender, BatchExportController queue, String[] arguments) {
        int page = arguments.length >= 2 ? Integer.parseInt(arguments[1]) : 1;
        if (page < 1) throw new IllegalArgumentException("Page must be at least 1");
        List<BatchExportJob> jobs = queue.snapshot();
        int pages = Math.max(1, (jobs.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) throw new IllegalArgumentException("Page exceeds " + pages);
        send(
            sender,
            "WikiShot batch: " + jobs.size()
                + " jobs, "
                + queue.waitingCount()
                + " waiting, "
                + queue.succeededCount()
                + " succeeded, "
                + queue.failedCount()
                + " failed, page "
                + page
                + "/"
                + pages);
        int start = (page - 1) * PAGE_SIZE;
        int end = Math.min(jobs.size(), start + PAGE_SIZE);
        for (int index = start; index < end; index++) {
            BatchExportJob job = jobs.get(index);
            send(
                sender,
                (index + 1) + ". ["
                    + job.state()
                    + "] "
                    + job.displayName
                    + " "
                    + job.request.output.width
                    + "x"
                    + job.request.output.height);
        }
    }

    private static void remove(ICommandSender sender, BatchExportController queue, String[] arguments) {
        if (arguments.length != 2) throw new IllegalArgumentException("Usage: /wiki batch remove <index>");
        int index = Integer.parseInt(arguments[1]);
        send(sender, queue.remove(index) ? "WikiShot: removed queue item " + index + "." : "WikiShot: invalid item.");
    }

    private static void retry(ICommandSender sender, BatchExportController queue) {
        int retried = queue.retryFailed();
        if (retried == 0) {
            send(sender, "WikiShot: no failed jobs to retry.");
            return;
        }
        queue.start();
        send(sender, "WikiShot: retrying " + retried + " failed jobs.");
    }

    private static void send(ICommandSender sender, String message) {
        sender.addChatMessage(new ChatComponentText(message));
    }
}
