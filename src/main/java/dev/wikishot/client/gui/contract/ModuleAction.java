package dev.wikishot.client.gui.contract;

/** Optional action exposed by a render module without teaching GuiWikiShot what the module renders. */
public interface ModuleAction {

    ModuleActionDescriptor descriptor();

    boolean isEnabled();

    /** User-facing explanation used while the action is disabled. */
    String disabledReason();

    ModuleActionResult execute();
}
