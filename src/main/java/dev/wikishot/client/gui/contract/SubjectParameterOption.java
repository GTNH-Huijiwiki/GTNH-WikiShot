package dev.wikishot.client.gui.contract;

/** One legal value of an {@link SubjectParameter.Kind#ENUM} parameter, with the label the GUI shows for it. */
public final class SubjectParameterOption {

    public final String value;
    public final String displayName;

    public SubjectParameterOption(String value, String displayName) {
        this.value = Contracts.requireText(value, "subject parameter option value");
        this.displayName = Contracts.requireText(displayName, "subject parameter option display name");
    }
}
