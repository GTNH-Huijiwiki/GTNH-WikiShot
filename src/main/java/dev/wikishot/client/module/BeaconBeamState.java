package dev.wikishot.client.module;

/**
 * Whether the vanilla beacon beams a structure's beacons carry are frozen on.
 *
 * <p>
 * The value is a preview-only switch over state the game already knows how to draw. Turning it on does not build
 * anything: it marks the frozen {@code TileEntityBeacon} instances complete, which is the one thing
 * {@code TileEntityBeaconRenderer} asks for before it draws the beam, and lets the vanilla TESR do the rest with
 * the vanilla texture. Turning it off touches nothing at all, which is why a stopped machine keeps its old cache
 * key, its old export name and its old pixels.
 * </p>
 */
enum BeaconBeamState {

    /** Nothing is marked complete; the renderer's beam scale stays at zero and no beam is drawn. */
    OFF(0),
    /** The structure's beacons are frozen in the state a working beacon is drawn with. */
    ON(1);

    static final BeaconBeamState DEFAULT = OFF;

    final int value;

    BeaconBeamState(int value) {
        this.value = value;
    }

    static BeaconBeamState fromValue(int value) {
        return value == ON.value ? ON : OFF;
    }

    /**
     * Empty when off, so every cache key this machine ever had before the feature existed stays byte for byte
     * what it was.
     */
    String cacheToken() {
        return this == ON ? "beam=on" : "";
    }

    /** Empty when off, for the same reason: an export made with the beam off must keep its old file name. */
    String exportToken() {
        return this == ON ? "-beam" : "";
    }
}
