package io.github.connerkward.caravanencounters.engine;

/** Lifecycle of one encounter instance. */
public enum EncounterPhase {
    /** Window placed on an edge, waiting for a party to project into it. */
    ARMED,
    /** A party entered the window this tick; the behaviour's onTrigger is about to run. */
    TRIGGERED,
    /** Entities spawned; the behaviour is ticking. */
    ACTIVE,
    /** Objective met (e.g. hostiles dead, captive freed, merchant dwell done). */
    RESOLVED,
    /** Timed out or party left; tear down. */
    EXPIRED,
    /** Tagged entities removed; the instance can be dropped. */
    CLEANED
}
