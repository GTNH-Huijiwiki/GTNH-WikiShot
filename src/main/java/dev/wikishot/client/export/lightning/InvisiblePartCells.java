package dev.wikishot.client.export.lightning;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Multiblock part blocks that draw nothing in game because another cell of the same structure draws their shape.
 *
 * <p>
 * Lightning cannot tell such a cell from one whose renderer it failed to record, so it fills it with a placeholder
 * cube, which would hide the model drawn around it. For the listed blocks the empty result is the correct one, and
 * their cells are written as air, which is what Lightning itself does with a cell it knows to be legitimately empty.
 * </p>
 *
 * <p>
 * The list only ever applies to a cell Lightning already marked as a placeholder, so a listed block that does produce
 * geometry is left exactly as captured. Add a block only after its structure has been checked in the 3D viewer.
 * </p>
 */
final class InvisiblePartCells {

    private static final String PLACEHOLDER_RENDER_MODE = "CapturePlaceholder";

    private static final Set<String> INVISIBLE = Collections.unmodifiableSet(
        new HashSet<>(
            Arrays.asList(
                // Infusion altar: the upper half of a pillar, drawn by the lower half.
                "Thaumcraft:blockStoneDevice:4",
                // Advanced alchemical furnace: every part is drawn by the furnace core's renderer.
                "Thaumcraft:blockAlchemyFurnace:1",
                "Thaumcraft:blockAlchemyFurnace:2",
                "Thaumcraft:blockAlchemyFurnace:3",
                "Thaumcraft:blockAlchemyFurnace:4",
                // Thaumatorium: the top half, drawn by the bottom half.
                "Thaumcraft:blockMetalDevice:11",
                // Curative vat: the interior, drawn by the vat itself.
                "ThaumicHorizons:vatInterior:0")));

    private InvisiblePartCells() {}

    /**
     * Rewrites the listed placeholder cells of a baked single-structure document to air.
     *
     * @return how many cells were rewritten
     */
    static int clear(JsonObject structure) {
        if (structure == null || !structure.has("blockPalette") || !structure.has("cellGrid")) return 0;
        JsonArray palette = structure.getAsJsonArray("blockPalette");
        JsonArray existingGrid = structure.getAsJsonArray("cellGrid");
        if (palette == null || existingGrid == null) return 0;
        Set<Integer> cleared = new HashSet<>();
        for (int index = 1; index < palette.size(); index++) {
            JsonElement element = palette.get(index);
            if (element == null || !element.isJsonObject()) continue;
            JsonObject entry = element.getAsJsonObject();
            if (!entry.has("renderMode") || !entry.has("registryId") || !entry.has("meta")) continue;
            if (!PLACEHOLDER_RENDER_MODE.equals(
                entry.get("renderMode")
                    .getAsString())) {
                continue;
            }
            String key = entry.get("registryId")
                .getAsString() + ':'
                + entry.get("meta")
                    .getAsInt();
            if (INVISIBLE.contains(key)) cleared.add(index);
        }
        if (cleared.isEmpty()) return 0;

        int cells = 0;
        // Minecraft 1.7.10 runs Gson 2.2.4, which cannot overwrite an array element: the grid is rebuilt.
        JsonArray grid = new JsonArray();
        for (JsonElement layer : existingGrid) {
            if (layer == null || !layer.isJsonArray()) return 0;
            JsonArray rows = new JsonArray();
            for (JsonElement row : layer.getAsJsonArray()) {
                if (row == null || !row.isJsonArray()) return 0;
                JsonArray columns = new JsonArray();
                for (JsonElement cell : row.getAsJsonArray()) {
                    if (cell == null || !cell.isJsonPrimitive()) return 0;
                    int index = cell.getAsInt();
                    if (cleared.contains(index)) {
                        index = 0;
                        cells++;
                    }
                    columns.add(new JsonPrimitive(index));
                }
                rows.add(columns);
            }
            grid.add(rows);
        }
        structure.add("cellGrid", grid);
        return cells;
    }
}
