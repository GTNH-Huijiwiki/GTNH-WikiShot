package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An immutable snapshot of one subject's adjustable parameters and their current values.
 *
 * <p>
 * The GUI reads this every frame and rebuilds its controls whenever {@link #revision} changes, so a module can
 * add, remove or re-range parameters between subjects without the GUI holding a stale control. The revision is
 * the module's to advance; it must change whenever the definitions or the values change.
 * </p>
 *
 * <p>
 * A snapshot with no definitions is the normal state for most modules, and the GUI draws nothing for it.
 * </p>
 */
public final class SubjectParameters {

    public final String subjectId;
    public final long revision;
    public final List<SubjectParameter> definitions;
    private final Map<String, String> values;

    public SubjectParameters(String subjectId, long revision, List<SubjectParameter> definitions,
        Map<String, String> values) {
        this.subjectId = Contracts.optionalText(subjectId);
        if (revision < 0L) throw new IllegalArgumentException("Subject parameter revision cannot be negative");
        this.revision = revision;
        List<SubjectParameter> copiedDefinitions = new ArrayList<>();
        Map<String, String> copiedValues = new LinkedHashMap<>();
        if (definitions != null) {
            for (SubjectParameter definition : definitions) {
                if (definition == null) continue;
                if (copiedValues.containsKey(definition.id)) {
                    throw new IllegalArgumentException("Duplicate subject parameter id: " + definition.id);
                }
                copiedDefinitions.add(definition);
                String supplied = values == null ? null : values.get(definition.id);
                copiedValues.put(definition.id, definition.sanitize(supplied));
            }
        }
        this.definitions = Collections.unmodifiableList(copiedDefinitions);
        this.values = Collections.unmodifiableMap(copiedValues);
    }

    public static SubjectParameters empty(String subjectId) {
        return new SubjectParameters(
            subjectId,
            0L,
            Collections.<SubjectParameter>emptyList(),
            Collections.<String, String>emptyMap());
    }

    public boolean isEmpty() {
        return definitions.isEmpty();
    }

    /** Current canonical value, always legal for its definition. */
    public String value(String parameterId) {
        String value = values.get(parameterId);
        return value == null ? "" : value;
    }

    public String displayValue(String parameterId) {
        SubjectParameter definition = definition(parameterId);
        return definition == null ? "" : definition.displayValue(value(parameterId));
    }

    public SubjectParameter definition(String parameterId) {
        for (SubjectParameter definition : definitions) {
            if (definition.id.equals(parameterId)) return definition;
        }
        return null;
    }

    /** Snapshot of every current value, for a module that wants to key a cache on the whole set. */
    public Map<String, String> values() {
        return values;
    }
}
