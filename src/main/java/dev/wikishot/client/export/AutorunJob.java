package dev.wikishot.client.export;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;

import dev.wikishot.client.gui.contract.OutputSettings;

/**
 * The job file of an unattended export run, as written by the user:
 *
 * <pre>
 * {
 *   "world": "wikishot-autorun",
 *   "quit": true,
 *   "catalogs": ["gregtech_multiblock"],
 *   "exports": [
 *     { "module": "other_multiblock", "format": "webp+json", "select": ["mod", "AWWayofTime"] },
 *     { "module": "gregtech_multiblock", "format": "webp", "select": ["id", "multimachine.assemblyline"],
 *       "parameters": { "channel.length": "16" } },
 *     { "module": "other_multiblock", "format": "png", "select": ["search", "altar"],
 *       "azimuth": 0, "elevation": 85, "size": 2048, "suffix": "-top" }
 *   ]
 * }
 * </pre>
 *
 * <p>
 * A running machine that moves also gets an animated WebP unless {@code "animations": false}. Exports made before
 * are copied from the render cache unless {@code "cache": false}.
 *
 * <p>
 * {@code select} takes the same words as {@code /wiki batch export}. {@code parameters} sets subject parameters the
 * way the GUI would; an unknown parameter or value rejects the entry. Camera and size fall back to the module's
 * default camera and 1024 pixels. {@code catalogs} writes each named module's subject list, which is where the ids
 * for {@code select} come from.
 * </p>
 */
public final class AutorunJob {

    private static final String DEFAULT_WORLD = "wikishot-autorun";

    private String world;
    private boolean quit;
    private Boolean animations;
    private Boolean cache;
    private List<String> catalogs;
    private List<Entry> exports;

    /** One selection of one module, in one or both formats. */
    public static final class Entry {

        private String module;
        private String format;
        private List<String> select;
        private Float azimuth;
        private Float elevation;
        private Double scale;
        private Integer size;
        private Boolean fastStructureWebp;
        private String suffix;
        private Map<String, String> parameters;

        public Map<String, String> parameters() {
            return parameters == null ? Collections.<String, String>emptyMap() : parameters;
        }

        public String module() {
            return module == null ? "" : module;
        }

        public String format() {
            return format == null ? "png" : format;
        }

        public String[] selection() {
            return select == null ? new String[0] : select.toArray(new String[0]);
        }

        public Float azimuth() {
            return azimuth;
        }

        public Float elevation() {
            return elevation;
        }

        public Double scale() {
            return scale;
        }

        public int size() {
            return size == null ? 1024 : size.intValue();
        }

        public boolean fastStructureWebp() {
            return fastStructureWebp == null ? OutputSettings.DEFAULT_FAST_STRUCTURE_WEBP : fastStructureWebp;
        }

        /** Appended to the exported file names, so two views of one subject stay distinguishable. */
        public String suffix() {
            return suffix == null ? "" : suffix;
        }
    }

    public static AutorunJob read(File file) throws IOException {
        try (Reader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            AutorunJob job = new Gson().fromJson(reader, AutorunJob.class);
            if (job == null) throw new IOException("Autorun job file is empty: " + file);
            job.world();
            return job;
        } catch (com.google.gson.JsonParseException | IllegalArgumentException malformed) {
            throw new IOException("Autorun job file is not valid: " + file, malformed);
        }
    }

    public String world() {
        String name = world == null || world.trim()
            .isEmpty() ? DEFAULT_WORLD : world.trim();
        if (name.length() > 64 || name.contains("..")
            || name.indexOf('/') >= 0
            || name.indexOf('\\') >= 0
            || name.indexOf(':') >= 0) {
            throw new IllegalArgumentException("Autorun world name must be a simple folder name: " + name);
        }
        return name;
    }

    public boolean quit() {
        return quit;
    }

    /** Whether running machines that move also get an animation; on unless the job says otherwise. */
    public boolean animations() {
        return animations == null || animations;
    }

    /** Whether an export made before is copied instead of made again; on unless the job says otherwise. */
    public boolean cache() {
        return cache == null || cache;
    }

    public List<String> catalogs() {
        return catalogs == null ? Collections.<String>emptyList() : catalogs;
    }

    public List<Entry> exports() {
        return exports == null ? new ArrayList<Entry>() : exports;
    }
}
