package dev.wikishot.client.gui.contract;

/** Stable presentation metadata for a module-contributed GUI action. */
public final class ModuleActionDescriptor {

    public final String id;
    public final String displayName;
    public final String tooltip;

    public ModuleActionDescriptor(String id, String displayName, String tooltip) {
        this.id = Contracts.requireIdentifier(id, "module action id");
        this.displayName = Contracts.requireText(displayName, "module action display name");
        this.tooltip = Contracts.optionalText(tooltip);
    }
}
