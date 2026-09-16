package dev.wikishot.selection;

/** Immutable inclusive cuboid selection in one dimension. */
public final class RegionSelection {

    public final int dimensionId;
    public final BlockPosition first;
    public final BlockPosition second;
    public final BlockPosition minimum;
    public final BlockPosition maximum;
    public final long sizeX;
    public final long sizeY;
    public final long sizeZ;
    public final long volume;

    public RegionSelection(int dimensionId, BlockPosition first, BlockPosition second) {
        if (first == null || second == null) throw new IllegalArgumentException("Both selection points are required");
        this.dimensionId = dimensionId;
        this.first = first;
        this.second = second;
        minimum = new BlockPosition(
            Math.min(first.x, second.x),
            Math.min(first.y, second.y),
            Math.min(first.z, second.z));
        maximum = new BlockPosition(
            Math.max(first.x, second.x),
            Math.max(first.y, second.y),
            Math.max(first.z, second.z));
        sizeX = inclusiveSize(minimum.x, maximum.x);
        sizeY = inclusiveSize(minimum.y, maximum.y);
        sizeZ = inclusiveSize(minimum.z, maximum.z);
        volume = checkedMultiply(checkedMultiply(sizeX, sizeY), sizeZ);
    }

    private static long inclusiveSize(int minimum, int maximum) {
        return (long) maximum - minimum + 1L;
    }

    private static long checkedMultiply(long left, long right) {
        if (left > Long.MAX_VALUE / right) throw new IllegalArgumentException("Selection volume is too large");
        return left * right;
    }
}
