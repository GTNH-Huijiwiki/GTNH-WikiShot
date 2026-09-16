package dev.wikishot.client.gui.contract;

public final class ModuleDescriptor {

    public final String id;
    public final String displayName;
    public final String description;
    public final PreviewCost previewCost;

    public ModuleDescriptor(String id, String displayName, String description, PreviewCost previewCost) {
        this.id = Contracts.requireIdentifier(id, "module id");
        this.displayName = Contracts.requireText(displayName, "module display name");
        this.description = description == null ? "" : description.trim();
        if (previewCost == null) throw new IllegalArgumentException("Preview cost is required");
        this.previewCost = previewCost;
    }

    public enum PreviewCost {
        LIGHT,
        MODERATE,
        EXPENSIVE
    }
}
