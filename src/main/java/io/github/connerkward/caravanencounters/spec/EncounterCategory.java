package io.github.connerkward.caravanencounters.spec;

/**
 * The port's five weighting categories (ambush 60 / action 10 / peaceful 15 / graveyard 5 /
 * nothing 10 by default). These are a port-side selection-shaping layer over the per-spec
 * {@code weight}; the mapping from {@link EventKind} is documented in {@code docs/decisions.md}.
 */
public enum EncounterCategory {
    AMBUSH,
    ACTION,
    PEACEFUL,
    GRAVEYARD,
    NOTHING;

    public static EncounterCategory from(EventKind kind) {
        return switch (kind) {
            case AMBUSH -> AMBUSH;
            case PATROL, RESCUE -> ACTION;
            case MERCHANT, WILDLIFE -> PEACEFUL;
            case NONE -> NOTHING;
        };
    }
}
