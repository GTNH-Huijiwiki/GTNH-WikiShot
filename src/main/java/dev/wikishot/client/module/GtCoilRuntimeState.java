package dev.wikishot.client.module;

/**
 * The two running states a heating-coil multiblock can be frozen in.
 *
 * <p>
 * GregTech does not have a block that means "a running coil". What it has is a <em>second metadata value</em>
 * for the same block: {@code BlockCasings5.getClientMeta(world, x, y, z)} returns
 * {@code world.getBlockMetadata(x, y, z) + 16} while {@code GTCoilTracker.isCoilActive(world, x, y, z)} is true,
 * and {@code BlockCasings5.getTextureIndex(meta)} / {@code getTextures(meta)} read that value back — every tier
 * texture is selected with {@code meta % 16} and the glowing overlay is added exactly when {@code meta >= 16}.
 * The block is never replaced, no TileEntity is involved and no animation is ticked: the whole difference between
 * a stopped coil and a running one is that one integer.
 * </p>
 *
 * <p>
 * So "working" here means: build the structure exactly as before, then write the metadata the game itself writes
 * when the machine is running, once, before the scene is frozen. Nothing advances afterwards, because the frozen
 * scene is only ever read.
 * </p>
 */
enum GtCoilRuntimeState {

    /** The structure as {@code construct} leaves it. The default, and what every export looked like before. */
    STOPPED(0),
    /** Every recognised heating coil carries its native active metadata. */
    WORKING(1);

    /** What the parameter travels as, so it fits the same integer machinery as every other parameter. */
    static final GtCoilRuntimeState DEFAULT = STOPPED;

    final int value;

    GtCoilRuntimeState(int value) {
        this.value = value;
    }

    static GtCoilRuntimeState fromValue(int value) {
        return value == WORKING.value ? WORKING : STOPPED;
    }

    static GtCoilRuntimeState fromStored(int value) {
        return fromValue(value);
    }

    /** The canonical string the parameter contract carries. */
    String optionValue() {
        return Integer.toString(value);
    }

    /**
     * The fragment this state adds to a structure's cache key; empty when stopped.
     *
     * <p>
     * Deliberately empty for {@link #STOPPED}: a running machine and a stopped one are different structures and
     * must never share a cache entry, but every key a stopped machine ever had must stay exactly what it was.
     * </p>
     */
    String cacheToken() {
        return this == WORKING ? "coil=on" : "";
    }

    /** The fragment this state adds to an export stem; empty when stopped, for the same reason. */
    String exportToken() {
        return this == WORKING ? "-run" : "";
    }
}
