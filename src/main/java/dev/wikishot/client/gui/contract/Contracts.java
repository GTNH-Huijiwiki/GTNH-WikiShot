package dev.wikishot.client.gui.contract;

final class Contracts {

    private Contracts() {}

    static String requireIdentifier(String value, String name) {
        String normalized = requireText(value, name);
        if (!normalized.matches("[A-Za-z0-9_.:-]+")) {
            throw new IllegalArgumentException(name + " contains unsupported characters: " + normalized);
        }
        return normalized;
    }

    static String requireText(String value, String name) {
        String normalized = optionalText(value);
        if (normalized.isEmpty()) throw new IllegalArgumentException(name + " is required");
        return normalized;
    }

    static String optionalText(String value) {
        return value == null ? "" : value.trim();
    }

    static void requireFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
