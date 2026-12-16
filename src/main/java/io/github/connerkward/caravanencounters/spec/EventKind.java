package io.github.connerkward.caravanencounters.spec;

import java.util.Locale;

/**
 * The encounter kind on a spec.
 *
 * <p>{@link #AMBUSH}, {@link #MERCHANT}, {@link #PATROL}, {@link #WILDLIFE}, {@link #NONE} are the
 * the default kinds . {@link #RESCUE}
 * is a port addition for the first-class Rescue archetype; default specs never use it, and the
 * loader tolerates it. Unknown kind strings fall back to {@link #AMBUSH} (default).
 */
public enum EventKind {
    AMBUSH,
    MERCHANT,
    PATROL,
    WILDLIFE,
    RESCUE,
    NONE;

    /** Parse a kind string from a spec, tolerating case and unknown values (→ AMBUSH). */
    public static EventKind parse(String s) {
        if (s == null) return AMBUSH;
        try {
            return EventKind.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return AMBUSH;
        }
    }
}
