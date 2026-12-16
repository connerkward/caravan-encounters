package io.github.connerkward.caravanencounters.engine;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.EncounterContext;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;

/**
 * Handles the default corpus's {@link EventKind#WILDLIFE} specs (e.g. a wolf pack), which the four
 * named port archetypes don't cover. Passive: spawn the group, let it wander, despawn on dwell/expiry.
 * Engine-owned (not one of the four spec archetypes).
 */
public final class WildlifePassiveBehaviour implements ArchetypeBehaviour {

    @Override
    public EventKind kind() {
        return EventKind.WILDLIFE;
    }

    @Override
    public void onTrigger(EncounterContext ctx) {
        for (Group g : ctx.spec().groups()) {
            ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), g, ctx.windowPoint());
        }
    }

    @Override
    public TickResult onTick(EncounterContext ctx) {
        long elapsed = ctx.gameTick() - ctx.instance().triggeredTick();
        if (elapsed > ctx.config().activeTimeoutTicks) return TickResult.EXPIRED;
        if (ctx.spawn().trackedEntities(ctx.level(), ctx.instance()).isEmpty()) return TickResult.RESOLVED;
        return TickResult.CONTINUE;
    }

    @Override
    public void onCleanup(EncounterContext ctx) {
        ctx.spawn().despawnTracked(ctx.level(), ctx.instance());
    }
}
