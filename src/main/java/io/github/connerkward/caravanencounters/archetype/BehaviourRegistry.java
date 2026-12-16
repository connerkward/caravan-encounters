package io.github.connerkward.caravanencounters.archetype;

import io.github.connerkward.caravanencounters.archetype.behaviour.AmbushBehaviour;
import io.github.connerkward.caravanencounters.archetype.behaviour.MerchantBehaviour;
import io.github.connerkward.caravanencounters.archetype.behaviour.PatrolBehaviour;
import io.github.connerkward.caravanencounters.archetype.behaviour.RescueBehaviour;
import io.github.connerkward.caravanencounters.engine.WildlifePassiveBehaviour;
import io.github.connerkward.caravanencounters.spec.EventKind;

import java.util.EnumMap;
import java.util.Map;

/**
 * Maps each {@link EventKind} to the behaviour that handles it. {@link EventKind#NONE} has no
 * behaviour (a "nothing" encounter — the engine consumes the window and spawns nothing).
 */
public final class BehaviourRegistry {

    private final Map<EventKind, ArchetypeBehaviour> byKind = new EnumMap<>(EventKind.class);

    public BehaviourRegistry() {
        register(new AmbushBehaviour());
        register(new MerchantBehaviour());
        register(new PatrolBehaviour());
        register(new RescueBehaviour());
        register(new WildlifePassiveBehaviour());
        // NONE intentionally unmapped.
    }

    private void register(ArchetypeBehaviour b) {
        byKind.put(b.kind(), b);
    }

    /** Null for NONE (handled by the engine as a no-spawn "nothing" encounter). */
    public ArchetypeBehaviour forKind(EventKind kind) {
        return byKind.get(kind);
    }
}
