package dev.wikishot.client.module;

/**
 * The states a blade-bearing multiblock's nine-cell rotor overlay can be frozen in.
 *
 * <p>
 * A large GregTech turbine draws its rotor as a <em>2D overlay on nine cells</em> — the 3x3 of the controller's own
 * plane, with the controller in the middle — and it has three of them, all nine cells changing together:
 * {@code TURBINE_NEW_EMPTY} (no rotor fitted, the centre cell near black), {@code TURBINE_NEW} (rotor fitted, blades
 * still) and {@code TURBINE_NEW_ACTIVE} (running). This enum is those three choices and nothing else: it changes no
 * block, no metadata and no NBT, only the two GregTech fields the machine itself uses to pick between them.
 * </p>
 *
 * <p>
 * The industrial centrifuge is the same mechanism with two states — it always has blades, so there is no empty
 * shell to draw. Which of the two sets of choices a machine offers is
 * {@link GtRotorOverlayCapability}'s business, not this enum's.
 * </p>
 */
enum GtRotorState {

    /** No rotor fitted: the empty-shell icons, whose centre cell is a near-black plate. */
    NONE(0),
    /**
     * A rotor fitted and the machine stopped: the blade icons, held still.
     *
     * <p>
     * The default, and deliberately so. It is a state the game itself has — nothing is frozen and nothing is faked
     * — and unlike {@link #SPINNING} it is reproducible, which is why it is what a build produces when the user has
     * not asked for anything else.
     * </p>
     */
    IDLE(1),
    /**
     * The machine running: the blade icons with GregTech's own four-frame animation.
     *
     * <p>
     * Offered, but never chosen automatically. The frame index comes from the client's global texture tick counter,
     * which keeps advancing for as long as the game is up, so two exports at identical settings land on two
     * different phases. That is a real property of the picture, not a defect to paper over.
     * </p>
     */
    SPINNING(2);

    /** What a build produces when nothing else was asked for. */
    static final GtRotorState DEFAULT = IDLE;

    /** What the parameter travels as, so it fits the same integer machinery as every other parameter. */
    final int value;

    GtRotorState(int value) {
        this.value = value;
    }

    static GtRotorState fromValue(int value) {
        for (GtRotorState state : values()) {
            if (state.value == value) return state;
        }
        return DEFAULT;
    }

    /** The canonical string the parameter contract carries. */
    String optionValue() {
        return Integer.toString(value);
    }

    /**
     * The fragment this state adds to a structure's cache key; empty for the default.
     *
     * <p>
     * Empty for {@link #DEFAULT} for the same reason the coil and beacon states are: every cache key and every
     * export stem this project produced before this parameter existed has to stay exactly what it was. Only the two
     * states a user has to ask for get a token.
     * </p>
     */
    String cacheToken() {
        if (this == NONE) return "rotor=none";
        if (this == SPINNING) return "rotor=spinning";
        return "";
    }

    /** The fragment this state adds to an export stem; empty for the default, for the same reason. */
    String exportToken() {
        if (this == NONE) return "-rotor-none";
        if (this == SPINNING) return "-rotor-spinning";
        return "";
    }
}
