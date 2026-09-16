package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One adjustable input a module declares for a subject.
 *
 * <p>
 * The type set is deliberately tiny — a bounded integer, a boolean, or a closed list of options — because the
 * generic GUI has to render every parameter of every present and future module without knowing what any of them
 * mean. Anything richer would eventually need the GUI to branch on a module or a machine, which is exactly what
 * this contract exists to prevent.
 * </p>
 *
 * <p>
 * Values travel as canonical strings in both directions. A module parses its own value; the GUI only ever moves
 * between legal values through {@link #nextValue(String)} and {@link #previousValue(String)}, so there is no
 * place for the GUI to invent one.
 * </p>
 *
 * <p>
 * A bounded integer is bounded on purpose. A module that cannot establish a real range for something must not
 * publish the parameter at all, because a guessed range is worse than a missing control: it invites the user to
 * ask for structures the machine never had.
 * </p>
 */
public final class SubjectParameter {

    public enum Kind {
        INTEGER,
        BOOLEAN,
        ENUM
    }

    private static final String TRUE = "true";
    private static final String FALSE = "false";

    public final String id;
    public final String displayName;
    public final String tooltip;
    public final Kind kind;
    public final String defaultValue;
    /** Inclusive; meaningful for {@link Kind#INTEGER} only. */
    public final int minimum;
    /** Inclusive; meaningful for {@link Kind#INTEGER} only. */
    public final int maximum;
    public final List<SubjectParameterOption> options;

    private SubjectParameter(String id, String displayName, String tooltip, Kind kind, String defaultValue, int minimum,
        int maximum, List<SubjectParameterOption> options) {
        this.id = Contracts.requireIdentifier(id, "subject parameter id");
        this.displayName = Contracts.requireText(displayName, "subject parameter display name");
        this.tooltip = Contracts.optionalText(tooltip);
        this.kind = kind;
        this.minimum = minimum;
        this.maximum = maximum;
        this.options = options;
        this.defaultValue = Contracts.requireText(defaultValue, "subject parameter default value");
        if (!isLegal(this.defaultValue)) {
            throw new IllegalArgumentException(
                "Subject parameter " + this.id + " default " + this.defaultValue + " is not a legal value");
        }
    }

    public static SubjectParameter integer(String id, String displayName, String tooltip, int minimum, int maximum,
        int defaultValue) {
        if (maximum < minimum) {
            throw new IllegalArgumentException("Subject parameter " + id + " has an inverted range");
        }
        return new SubjectParameter(
            id,
            displayName,
            tooltip,
            Kind.INTEGER,
            minimum,
            maximum,
            Integer.toString(defaultValue));
    }

    public static SubjectParameter bool(String id, String displayName, String tooltip, boolean defaultValue) {
        return new SubjectParameter(
            id,
            displayName,
            tooltip,
            Kind.BOOLEAN,
            defaultValue ? TRUE : FALSE,
            0,
            0,
            Collections.<SubjectParameterOption>emptyList());
    }

    public static SubjectParameter enumeration(String id, String displayName, String tooltip,
        List<SubjectParameterOption> options, String defaultValue) {
        if (options == null || options.isEmpty()) {
            throw new IllegalArgumentException("Subject parameter " + id + " needs at least one option");
        }
        return new SubjectParameter(
            id,
            displayName,
            tooltip,
            Kind.ENUM,
            defaultValue,
            0,
            0,
            Collections.unmodifiableList(new ArrayList<>(options)));
    }

    private SubjectParameter(String id, String displayName, String tooltip, Kind kind, int minimum, int maximum,
        String defaultValue) {
        this(
            id,
            displayName,
            tooltip,
            kind,
            defaultValue,
            minimum,
            maximum,
            Collections.<SubjectParameterOption>emptyList());
    }

    public boolean isLegal(String value) {
        if (value == null) return false;
        switch (kind) {
            case INTEGER: {
                Integer parsed = parseInteger(value);
                return parsed != null && parsed.intValue() >= minimum && parsed.intValue() <= maximum;
            }
            case BOOLEAN:
                return TRUE.equals(value) || FALSE.equals(value);
            case ENUM:
                for (SubjectParameterOption option : options) {
                    if (option.value.equals(value)) return true;
                }
                return false;
            default:
                return false;
        }
    }

    /** Canonical form of a value, or the default when the value is not legal for this parameter. */
    public String sanitize(String value) {
        return isLegal(value) ? value : defaultValue;
    }

    /** Next legal value, wrapping around; the GUI never constructs a value itself. */
    public String nextValue(String current) {
        return step(current, 1);
    }

    /** Previous legal value, wrapping around. */
    public String previousValue(String current) {
        return step(current, -1);
    }

    /** Label for a value: enum labels resolve, everything else prints its canonical form. */
    public String displayValue(String value) {
        String sanitized = sanitize(value);
        if (kind == Kind.ENUM) {
            for (SubjectParameterOption option : options) {
                if (option.value.equals(sanitized)) return option.displayName;
            }
        }
        return sanitized;
    }

    private String step(String current, int direction) {
        String sanitized = sanitize(current);
        switch (kind) {
            case INTEGER: {
                int span = maximum - minimum + 1;
                if (span <= 1) return sanitized;
                int value = parseInteger(sanitized).intValue();
                int offset = Math.floorMod(value - minimum + direction, span);
                return Integer.toString(minimum + offset);
            }
            case BOOLEAN:
                return TRUE.equals(sanitized) ? FALSE : TRUE;
            case ENUM: {
                if (options.size() <= 1) return sanitized;
                int index = 0;
                for (int position = 0; position < options.size(); position++) {
                    if (options.get(position).value.equals(sanitized)) {
                        index = position;
                        break;
                    }
                }
                return options.get(Math.floorMod(index + direction, options.size())).value;
            }
            default:
                return sanitized;
        }
    }

    private static Integer parseInteger(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException notAnInteger) {
            return null;
        }
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s[%s]", id, kind);
    }
}
