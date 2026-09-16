package dev.wikishot.selection;

/** User-facing result of attempting to change one selection point. */
public final class SelectionUpdate {

    public final boolean accepted;
    public final String translationKey;
    public final Object[] translationArguments;
    public final RegionSelection selection;

    private SelectionUpdate(boolean accepted, String translationKey, RegionSelection selection, Object... arguments) {
        this.accepted = accepted;
        this.translationKey = translationKey;
        this.translationArguments = arguments == null ? new Object[0] : arguments.clone();
        this.selection = selection;
    }

    static SelectionUpdate point(String pointName, int dimensionId, BlockPosition position) {
        return new SelectionUpdate(
            true,
            "message.wikishot.selection.point",
            null,
            pointName,
            dimensionId,
            position.x,
            position.y,
            position.z);
    }

    static SelectionUpdate complete(String pointName, RegionSelection selection) {
        return new SelectionUpdate(
            true,
            "message.wikishot.selection.complete",
            selection,
            pointName,
            selection.dimensionId,
            selection.first.x,
            selection.first.y,
            selection.first.z,
            selection.second.x,
            selection.second.y,
            selection.second.z,
            selection.sizeX,
            selection.sizeY,
            selection.sizeZ,
            selection.volume);
    }

    static SelectionUpdate dimensionMismatch(int activeDimension, int attemptedDimension) {
        return new SelectionUpdate(
            false,
            "message.wikishot.selection.dimension_mismatch",
            null,
            activeDimension,
            attemptedDimension);
    }
}
