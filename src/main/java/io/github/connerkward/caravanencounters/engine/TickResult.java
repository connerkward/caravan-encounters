package io.github.connerkward.caravanencounters.engine;

/** What a behaviour's per-tick update reports back to the engine. */
public enum TickResult {
    /** Still running. */
    CONTINUE,
    /** Objective met; engine moves the instance to RESOLVED then cleans it up. */
    RESOLVED,
    /** Timed out / failed; engine moves the instance to EXPIRED then cleans it up. */
    EXPIRED
}
