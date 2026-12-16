package io.github.connerkward.caravanencounters.archetype;

import io.github.connerkward.caravanencounters.engine.TickResult;
import io.github.connerkward.caravanencounters.spec.EventKind;

/**
 * A pluggable encounter behaviour (Ambush / Merchant / Patrol / Rescue). The engine owns the
 * lifecycle; a behaviour only implements what happens at trigger, each active tick, and on cleanup.
 * Implementations are stateless — all per-instance state lives on the
 * {@link io.github.connerkward.caravanencounters.engine.EncounterInstance} (its
 * {@code behaviourData} NBT) so it survives restart.
 */
public interface ArchetypeBehaviour {

    /** The kind this behaviour handles (one behaviour per {@link EventKind}). */
    EventKind kind();

    /** Spawn the encounter at the window. Called once when the instance moves ARMED → TRIGGERED. */
    void onTrigger(EncounterContext ctx);

    /** Advance the encounter. Called on the engine's trigger-check interval while ACTIVE. */
    TickResult onTick(EncounterContext ctx);

    /** Tear down: despawn remaining tracked entities / captives / guards. Called on RESOLVED or EXPIRED. */
    void onCleanup(EncounterContext ctx);
}
