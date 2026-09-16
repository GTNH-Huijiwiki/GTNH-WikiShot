package dev.wikishot.client.gui.contract;

/** Result returned to the generic GUI after executing a module-contributed action. */
public final class ModuleActionResult {

    public final boolean success;
    public final String message;
    public final boolean refreshSubjects;

    private ModuleActionResult(boolean success, String message, boolean refreshSubjects) {
        this.success = success;
        this.message = Contracts.requireText(message, "module action result message");
        this.refreshSubjects = refreshSubjects;
    }

    public static ModuleActionResult success(String message, boolean refreshSubjects) {
        return new ModuleActionResult(true, message, refreshSubjects);
    }

    public static ModuleActionResult failure(String message) {
        return new ModuleActionResult(false, message, false);
    }
}
