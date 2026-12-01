package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.client.Minecraft;

import org.apache.commons.io.IOUtils;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;

/**
 * Remembers what queued exports wrote, so that asking for the same thing again copies the files instead of building,
 * rendering and capturing it again.
 *
 * <p>
 * Unlike a cache keyed by the finished pixels, which still has to render to know them, the key is everything that goes
 * into a render: the request (subject, parameters, camera, size, background, format), the installed mods with their
 * jars, the resource packs and the language. This mod's own jar and the scene capture mod's are hashed by content, so
 * a new build of either renders everything again. Only subjects that are fully described by their identifier are kept;
 * a captured selection of the world can change under the same name. Delete the cache directory, or switch it off in an
 * autorun job, to force fresh renders — which is also how to check that two renders agree.
 * </p>
 */
final class RenderCache {

    private static final String STEM_FILE = "stem.txt";
    /** Stored files are named by what follows the export's base name, behind this marker. */
    private static final String MARKER = "@";

    private final File minecraftDirectory;
    private final File root;
    private String environment;

    RenderCache(File minecraftDirectory) {
        this.minecraftDirectory = minecraftDirectory;
        this.root = new File(minecraftDirectory, "wikishot/cache");
    }

    String key(ExportRequest request, boolean animations) {
        StringBuilder text = new StringBuilder(environment()).append('\n')
            .append(request.moduleId)
            .append('\n')
            .append(request.subjectId)
            .append('\n')
            .append(request.format)
            .append('\n')
            .append(request.fileSuffix)
            .append('\n')
            .append(new TreeMap<>(request.subjectParameters))
            .append('\n');
        if (request.format != ExportFormat.PNG && request.output.fastStructureWebp)
            text.append("fast-structure-webp\n");
        CameraInteractionState camera = request.camera;
        for (Object value : new Object[] { camera.projection, camera.azimuth, camera.elevation, camera.roll,
            camera.orthographicScale, camera.perspectiveDistanceScale, camera.fieldOfView, camera.targetOffsetX,
            camera.targetOffsetY, camera.targetOffsetZ, camera.screenOffsetX, camera.screenOffsetY,
            request.output.width, request.output.height, request.output.background.transparent,
            request.output.background.clearRed(), request.output.background.clearGreen(),
            request.output.background.clearBlue(), request.output.background.clearAlpha(), animations }) {
            text.append(value)
                .append(',');
        }
        return sha1(
            text.toString()
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Copies a remembered export into today's directory.
     *
     * @return the files written, or {@code null} when this export is not remembered
     */
    ExportFiles restore(String key, ExportRequest request, Date date) throws IOException {
        File entry = directory(key);
        File stemFile = new File(entry, STEM_FILE);
        File main = new File(entry, MARKER + "." + request.format.extension);
        if (!stemFile.isFile() || !main.isFile()) return null;
        if (request.format == ExportFormat.LIGHTNING_SCENE && !new File(entry, MARKER + ".webp").isFile()) return null;
        File[] stored = entry.listFiles(
            file -> file.isFile() && file.getName()
                .startsWith(MARKER) && !file.equals(main));
        if (stored == null) return null;
        String stem = new String(Files.readAllBytes(stemFile.toPath()), StandardCharsets.UTF_8);
        try (InputStream cached = Files.newInputStream(main.toPath())) {
            return restoreFiles(request, date, stem, cached, stored);
        }
    }

    ExportFiles restoreFiles(ExportRequest request, Date date, String stem, InputStream cached, File[] stored)
        throws IOException {
        try (ExportPathResolver.ReservedMain main = ExportPathResolver
            .reserve(minecraftDirectory, request.moduleId, stem, request.format.extension, date)) {
            try (OutputStream target = Files.newOutputStream(main.file.toPath(), StandardOpenOption.WRITE)) {
                IOUtils.copyLarge(cached, target);
            }
            List<File> companions = new ArrayList<>(stored.length);
            for (File file : stored) {
                String suffix = file.getName()
                    .substring(MARKER.length());
                companions.add(
                    ExportPathResolver.writeCompanion(
                        main.file,
                        "",
                        suffix,
                        target -> Files.copy(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)));
            }
            ExportFiles restored = new ExportFiles(stem, main.file, companions);
            main.commit();
            return restored;
        }
    }

    /** Keeps an export's files. A failure only costs the next run a render, so it is logged and dropped. */
    void store(String key, ExportFiles exported) {
        try {
            String base = ExportPathResolver.stem(exported.main);
            List<File> files = new ArrayList<>(exported.companions);
            files.add(exported.main);
            // A Java 8 PNG fallback has a prefixed name; render it again on a runtime which may support WebP.
            for (File file : files) {
                if (!file.getName()
                    .startsWith(base)) return;
            }
            File entry = directory(key);
            File parent = entry.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
            File staging = new File(parent, key + ".tmp-" + System.nanoTime());
            if (!staging.mkdirs()) throw new IOException("Cannot create " + staging);
            boolean moved = false;
            try {
                for (File file : files) {
                    Files.copy(
                        file.toPath(),
                        new File(
                            staging,
                            MARKER + file.getName()
                                .substring(base.length())).toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                }
                Files.write(
                    new File(staging, STEM_FILE).toPath(),
                    exported.requestedStem.getBytes(StandardCharsets.UTF_8));
                if (entry.exists()) deleteTree(entry);
                try {
                    Files.move(staging.toPath(), entry.toPath(), StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException fallback) {
                    Files.move(staging.toPath(), entry.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                moved = true;
            } finally {
                if (!moved) deleteTree(staging);
            }
        } catch (IOException failure) {
            WikiShot.LOG.warn("Export not cached: {}", exported.main.getName(), failure);
        }
    }

    private static void deleteTree(File target) {
        if (target == null || !target.exists()) return;
        File[] children = target.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        target.delete();
    }

    private File directory(String key) {
        return new File(new File(root, key.substring(0, 2)), key);
    }

    private String environment() {
        if (environment != null) return environment;
        Map<String, String> mods = new TreeMap<>();
        for (ModContainer mod : Loader.instance()
            .getActiveModList()) {
            File source = mod.getSource();
            String jar = source != null && source.isFile() ? source.getName() + ':' + source.length() : "";
            String id = mod.getModId()
                .toLowerCase(java.util.Locale.ROOT);
            if (source != null && source.isFile() && (id.equals(WikiShot.MODID) || id.equals("lightning"))) {
                try (InputStream stream = Files.newInputStream(source.toPath())) {
                    jar = sha1(IOUtils.toByteArray(stream));
                } catch (IOException unreadable) {
                    throw new IllegalStateException("Cannot read " + source, unreadable);
                }
            }
            mods.put(id, mod.getVersion() + ' ' + jar);
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        environment = mods + "\n"
            + minecraft.gameSettings.resourcePacks
            + "\n"
            + minecraft.getLanguageManager()
                .getCurrentLanguage()
                .getLanguageCode();
        return environment;
    }

    private static String sha1(byte[] data) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-1")
                .digest(data)) {
                hex.append(Character.forDigit((value >> 4) & 15, 16))
                    .append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
