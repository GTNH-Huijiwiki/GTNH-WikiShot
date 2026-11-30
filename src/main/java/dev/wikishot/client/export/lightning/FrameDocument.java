package dev.wikishot.client.export.lightning;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Rewrites Lightning's single-structure envelope into the viewer's frame form with one frame.
 *
 * <p>
 * Only the frame form can say where the viewer's camera starts. Reading a single-structure scene, the viewer builds
 * the document's metadata itself and drops everything else; reading {@code format_version} 2.0 it keeps the
 * {@code meta} it is given, {@code embed_initial_view} included. The Wiki already holds scenes of this form. The
 * rewrite is the same one the viewer performs on a single-structure scene when it opens it: the block data moves into
 * the frame unchanged and the shared tables stay where they are.
 * </p>
 */
final class FrameDocument {

    private static final String ENCODING = "gzip+base64";
    /** The parts of a single-structure payload that describe one frame's blocks. */
    private static final String[] FRAME_KEYS = { "cellGrid", "blockPalette", "cellPartsGrid", "partLists" };

    /**
     * What ChromaticTooltips writes into a tooltip line in place of a drawn component: a number it counts up on every
     * request. The viewer cannot draw the component, and the number would make two exports of one machine differ.
     */
    private static final Pattern COMPONENT_MARKER = Pattern.compile("§z[0-9]+§Z");

    /**
     * Block data a machine draws at random each time it is built, which would make two exports of it differ: the matrix
     * of TecTech's uncertainty resolver. The viewer does not use it.
     */
    private static final String[] RANDOM_BLOCK_DATA = { "mMat" };

    /**
     * Language keys, each followed by a number, of the quotes a machine's tooltip picks one of at random. The line is
     * left out.
     */
    private static final String[] RANDOM_QUOTE_KEYS = { "gt.blockmachines.multimachine.ig.elevator.lore",
        "gt.blockmachines.multimachine.ig.dyson.lore", "gt.blockmachines.multimachine.ig.siphon.lore" };

    private FrameDocument() {}

    /** Rewrites {@code envelope} in place. */
    static void apply(JsonObject envelope, JsonObject initialView) throws IOException {
        JsonElement encoding = envelope.get("payloadEncoding");
        if (encoding == null || !ENCODING.equals(encoding.getAsString())) {
            throw new IOException("Unexpected Lightning payload encoding: " + encoding);
        }
        JsonObject meta = envelope.getAsJsonObject("meta");
        JsonObject structure = decode(
            envelope.get("payload")
                .getAsString());
        if (!structure.has("cellGrid") || !structure.has("blockPalette")) {
            throw new IOException("Unexpected Lightning payload: no single structure in it");
        }
        String label = text(meta, "label");

        JsonObject frameStructure = new JsonObject();
        frameStructure.addProperty("geometryPhase", "baked");
        for (String key : FRAME_KEYS) {
            JsonElement value = structure.remove(key);
            if (value != null) frameStructure.add(key, value);
        }
        removeRandomBlockData(frameStructure.getAsJsonArray("blockPalette"));
        JsonObject frame = new JsonObject();
        frame.addProperty("index", Integer.valueOf(0));
        frame.addProperty("label", label);
        frame.add("structure", frameStructure);
        JsonArray frames = new JsonArray();
        frames.add(frame);

        JsonObject origin = new JsonObject();
        for (String axis : new String[] { "x", "y", "z" }) origin.addProperty(axis, Integer.valueOf(0));
        JsonObject documentMeta = new JsonObject();
        documentMeta.addProperty("name", label);
        documentMeta.addProperty("author", text(meta, "author"));
        documentMeta.addProperty("created_at_ms", Integer.valueOf(0));
        documentMeta.add("description", new JsonPrimitive(""));
        documentMeta.add("tags", new JsonArray());
        documentMeta.add("origin", origin);
        documentMeta.add("embed_initial_view", initialView);

        JsonObject document = new JsonObject();
        document.addProperty("format_version", "2.0");
        document.add("meta", documentMeta);
        document.add("frames", frames);
        document.add("annotations", new JsonArray());
        document.add("labels", new JsonArray());
        // Textures, tooltips and the other tables every frame shares.
        for (java.util.Map.Entry<String, JsonElement> shared : structure.entrySet()) {
            if (!document.has(shared.getKey())) document.add(shared.getKey(), shared.getValue());
        }
        withoutVaryingText(document, randomQuoteLines());
        envelope.addProperty("payload", encode(document));
    }

    private static void removeRandomBlockData(JsonArray blockPalette) {
        for (JsonElement block : blockPalette) {
            JsonElement data = block.getAsJsonObject()
                .get("nbt");
            if (data == null || !data.isJsonObject()) continue;
            for (String key : RANDOM_BLOCK_DATA) data.getAsJsonObject()
                .remove(key);
        }
    }

    /** What a quote may start with in its language file: how often it is to be picked, which is not shown. */
    private static final Pattern QUOTE_WEIGHT = Pattern.compile("^[0-9]+:");

    /** Every tooltip line a random quote can come out as, in the language of this export. */
    private static Set<String> randomQuoteLines() {
        Set<String> lines = new HashSet<>();
        for (String key : RANDOM_QUOTE_KEYS) {
            for (int index = 0; StatCollector.canTranslate(key + index); index++) {
                String quote = QUOTE_WEIGHT.matcher(StatCollector.translateToLocal(key + index))
                    .replaceFirst("");
                lines.add(EnumChatFormatting.ITALIC + quote);
            }
        }
        return lines;
    }

    /**
     * Drops the markers and the random quotes wherever they sit, and with them the lines left empty. Objects are
     * changed in
     * place; the Gson that Minecraft ships cannot take a line out of an array, so a changed array is a new one.
     */
    private static JsonElement withoutVaryingText(JsonElement element, Set<String> quotes) {
        if (element.isJsonObject()) {
            for (java.util.Map.Entry<String, JsonElement> entry : element.getAsJsonObject()
                .entrySet()) {
                entry.setValue(withoutVaryingText(entry.getValue(), quotes));
            }
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            JsonArray kept = new JsonArray();
            boolean changed = false;
            for (JsonElement item : array) {
                JsonElement cleaned = withoutVaryingText(item, quotes);
                changed |= cleaned != item;
                if (cleaned == item || !cleaned.isJsonPrimitive()
                    || !cleaned.getAsString()
                        .isEmpty()) {
                    kept.add(cleaned);
                }
            }
            if (changed) return kept;
        } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive()
            .isString()) {
                if (quotes.contains(element.getAsString())) return new JsonPrimitive("");
                java.util.regex.Matcher marker = COMPONENT_MARKER.matcher(element.getAsString());
                if (marker.find()) return new JsonPrimitive(marker.replaceAll(""));
            }
        return element;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static JsonObject decode(String payload) throws IOException {
        try (InputStream gzip = new GZIPInputStream(
            new ByteArrayInputStream(
                Base64.getDecoder()
                    .decode(payload)))) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            for (int read = gzip.read(buffer); read >= 0; read = gzip.read(buffer)) bytes.write(buffer, 0, read);
            return new JsonParser().parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8))
                .getAsJsonObject();
        }
    }

    private static String encode(JsonObject document) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (OutputStream gzip = new GZIPOutputStream(bytes);
            Writer writer = new OutputStreamWriter(gzip, StandardCharsets.UTF_8)) {
            new Gson().toJson(document, writer);
        }
        return Base64.getEncoder()
            .encodeToString(bytes.toByteArray());
    }
}
