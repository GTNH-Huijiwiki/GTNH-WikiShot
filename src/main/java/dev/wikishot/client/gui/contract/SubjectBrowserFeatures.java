package dev.wikishot.client.gui.contract;

/** Module-declared subject browser affordances; unsupported controls remain absent instead of becoming dead UI. */
public final class SubjectBrowserFeatures {

    public static final SubjectBrowserFeatures RECENT_ONLY = new SubjectBrowserFeatures(true, true, true, false, false);
    public static final SubjectBrowserFeatures NONE = new SubjectBrowserFeatures(false, false, false, false, false);

    public final boolean search;
    public final boolean subjectCount;
    public final boolean recentSubjects;
    public final boolean favorites;
    public final boolean categoryFilters;

    public SubjectBrowserFeatures(boolean recentSubjects, boolean favorites, boolean categoryFilters) {
        this(true, true, recentSubjects, favorites, categoryFilters);
    }

    public SubjectBrowserFeatures(boolean search, boolean subjectCount, boolean recentSubjects, boolean favorites,
        boolean categoryFilters) {
        this.search = search;
        this.subjectCount = subjectCount;
        this.recentSubjects = recentSubjects;
        this.favorites = favorites;
        this.categoryFilters = categoryFilters;
    }
}
