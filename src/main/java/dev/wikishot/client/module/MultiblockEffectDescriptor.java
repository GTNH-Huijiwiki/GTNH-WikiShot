package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable identity and provenance of one multiblock running effect.
 *
 * <p>
 * The three class names are not decoration. A native effect is a chain — a controller decides the state, a
 * dedicated TileEntity carries it, and a TileEntitySpecialRenderer draws it — and a failure can happen at any
 * link. Naming all three here means the GUI, the logs and the export file can say which link is which without
 * anything else in WikiShot knowing what a multiblock is.
 * </p>
 */
final class MultiblockEffectDescriptor {

    private final String subjectId;
    private final String exportFileStem;
    private final String englishName;
    private final String chineseName;
    private final String modId;
    private final String controllerClassName;
    private final String effectTileEntityClassName;
    private final String rendererClassName;
    private final List<String> searchAliases;
    private final List<String> tags;

    MultiblockEffectDescriptor(String subjectId, String exportFileStem, String englishName, String chineseName,
        String modId, String controllerClassName, String effectTileEntityClassName, String rendererClassName,
        List<String> searchAliases, List<String> tags) {
        this.subjectId = require(subjectId, "subject id");
        this.exportFileStem = require(exportFileStem, "export file stem");
        this.englishName = require(englishName, "english name");
        this.chineseName = chineseName == null ? "" : chineseName.trim();
        this.modId = require(modId, "mod id");
        this.controllerClassName = require(controllerClassName, "controller class name");
        this.effectTileEntityClassName = require(effectTileEntityClassName, "effect TileEntity class name");
        this.rendererClassName = require(rendererClassName, "renderer class name");
        this.searchAliases = immutable(searchAliases);
        this.tags = immutable(tags);
    }

    String subjectId() {
        return subjectId;
    }

    String exportFileStem() {
        return exportFileStem;
    }

    String englishName() {
        return englishName;
    }

    String chineseName() {
        return chineseName;
    }

    String modId() {
        return modId;
    }

    String controllerClassName() {
        return controllerClassName;
    }

    String effectTileEntityClassName() {
        return effectTileEntityClassName;
    }

    String rendererClassName() {
        return rendererClassName;
    }

    List<String> searchAliases() {
        return searchAliases;
    }

    List<String> tags() {
        return tags;
    }

    private static String require(String value, String what) {
        if (value == null || value.trim()
            .isEmpty()) {
            throw new IllegalArgumentException("A multiblock effect " + what + " is required");
        }
        return value.trim();
    }

    private static List<String> immutable(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> copy = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.trim()
                .isEmpty()) {
                copy.add(value.trim());
            }
        }
        return Collections.unmodifiableList(copy);
    }
}
