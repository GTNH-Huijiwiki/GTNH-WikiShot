package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable metadata for one deterministic entity variant.
 *
 * <p>
 * A descriptor only describes identity and searchable names. Creating the entity and applying the variant data
 * stays in {@link EntityVariantProvider}, so the catalog can be built without instantiating anything.
 * </p>
 */
public final class EntityVariantDescriptor {

    /** Separates the base entity registry name from the stable variant id inside a subject id. */
    public static final char SUBJECT_SEPARATOR = '/';

    private final String baseEntityId;
    private final String variantId;
    private final String englishName;
    private final String chineseName;
    private final List<String> searchAliases;
    private final List<String> tags;

    public EntityVariantDescriptor(String baseEntityId, String variantId, String englishName, String chineseName,
        List<String> searchAliases, List<String> tags) {
        this.baseEntityId = requireText(baseEntityId, "base entity id");
        this.variantId = requireVariantId(variantId);
        this.englishName = requireText(englishName, "variant english name");
        // Optional: a modded profession discovered at runtime may have no Chinese localisation at all, and
        // inventing one would be worse than falling back to the English name.
        this.chineseName = chineseName == null ? "" : chineseName.trim();
        this.searchAliases = immutableStrings(searchAliases);
        this.tags = immutableStrings(tags);
    }

    /** Registry name of the entity which is instantiated before the variant is applied. */
    public String baseEntityId() {
        return baseEntityId;
    }

    /** Stable, revision-free variant id; unique within one base entity. */
    public String variantId() {
        return variantId;
    }

    public String englishName() {
        return englishName;
    }

    public String chineseName() {
        return chineseName;
    }

    public List<String> searchAliases() {
        return searchAliases;
    }

    public List<String> tags() {
        return tags;
    }

    /** Stable GUI/export identity, for example {@code Villager/farmer}. */
    public String subjectId() {
        return baseEntityId + SUBJECT_SEPARATOR + variantId;
    }

    /** Export stem which keeps the base registry name readable while separating professions. */
    public String exportFileStem() {
        return baseEntityId + "-" + variantId;
    }

    private static String requireVariantId(String value) {
        String normalized = requireText(value, "variant id");
        if (!normalized.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("variant id contains unsupported characters: " + normalized);
        }
        return normalized;
    }

    private static String requireText(String value, String name) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) throw new IllegalArgumentException(name + " is required");
        return normalized;
    }

    private static List<String> immutableStrings(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> copy = new ArrayList<>(values.size());
        for (String value : values) {
            String normalized = value == null ? "" : value.trim();
            if (!normalized.isEmpty() && !copy.contains(normalized)) copy.add(normalized);
        }
        return Collections.unmodifiableList(copy);
    }
}
