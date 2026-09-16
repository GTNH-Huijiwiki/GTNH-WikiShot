package dev.wikishot.selection;

import dev.wikishot.WikiShot;

/** Owns the current client selection without retaining a World or block instances. */
public final class RegionSelectionService {

    public static final RegionSelectionService INSTANCE = new RegionSelectionService();

    private Integer dimensionId;
    private BlockPosition first;
    private BlockPosition second;
    private RegionSelection selection;

    private RegionSelectionService() {}

    public synchronized SelectionUpdate setFirst(int dimension, BlockPosition position) {
        return setPoint(true, dimension, position);
    }

    public synchronized SelectionUpdate setSecond(int dimension, BlockPosition position) {
        return setPoint(false, dimension, position);
    }

    public synchronized BlockPosition first() {
        return first;
    }

    public synchronized BlockPosition second() {
        return second;
    }

    public synchronized RegionSelection selection() {
        return selection;
    }

    public synchronized boolean hasAnyPoint() {
        return first != null || second != null;
    }

    public synchronized void clear(String reason) {
        if (!hasAnyPoint()) return;
        WikiShot.LOG.info(
            "Region selection cleared: reason={}, dimension={}, first={}, second={}",
            reason,
            dimensionId,
            first,
            second);
        dimensionId = null;
        first = null;
        second = null;
        selection = null;
    }

    private SelectionUpdate setPoint(boolean isFirst, int dimension, BlockPosition position) {
        if (position == null) throw new IllegalArgumentException("Selection position is required");
        if (dimensionId != null && dimensionId != dimension) {
            WikiShot.LOG.warn(
                "Region selection rejected: reason=cross-dimension, activeDimension={}, attemptedDimension={}, "
                    + "position={}",
                dimensionId,
                dimension,
                position);
            return SelectionUpdate.dimensionMismatch(dimensionId, dimension);
        }
        dimensionId = dimension;
        if (isFirst) first = position;
        else second = position;
        String pointName = isFirst ? "A" : "B";
        if (first == null || second == null) {
            selection = null;
            WikiShot.LOG.info(
                "Region selection point updated: point={}, dimension={}, position={}, complete=false",
                pointName,
                dimension,
                position);
            return SelectionUpdate.point(pointName, dimension, position);
        }
        selection = new RegionSelection(dimension, first, second);
        WikiShot.LOG.info(
            "Region selection completed: point={}, dimension={}, first={}, second={}, min={}, max={}, "
                + "size={}x{}x{}, volume={}",
            pointName,
            dimension,
            first,
            second,
            selection.minimum,
            selection.maximum,
            selection.sizeX,
            selection.sizeY,
            selection.sizeZ,
            selection.volume);
        return SelectionUpdate.complete(pointName, selection);
    }
}
