package io.github.connerkward.caravanencounters.archetype.behaviour;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.EncounterContext;
import io.github.connerkward.caravanencounters.engine.TickResult;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * MERCHANT: spawn the trader group(s) from the spec (wandering_trader / villager, already carrying
 * their Offers via the spec's NBT) at the window and let the party trade for a dwell window.
 *
 * <p>Resolved when the dwell elapses OR every tracked trader is dead/gone, whichever comes first;
 * expires defensively if something keeps the instance ACTIVE far past the normal dwell (the generic
 * {@code activeTimeoutTicks} safety net — in practice the dwell window below is well under it).
 *
 * <p>Sonnet · Claude Code · local
 */
public final class MerchantBehaviour implements ArchetypeBehaviour {

    /**
     * How long the trader lingers before the encounter resolves on its own, in game ticks.
     * 2400 ticks = 2 in-game minutes of real time (20 ticks/s) — long enough to browse offers,
     * short enough not to squat on the road forever. Chosen over {@code activeTimeoutTicks}
     * (6000 by default) because a merchant stall shouldn't need the full generic timeout.
     */
    private static final long DWELL_TICKS = 2400L;

    /** behaviourData key: the game tick at which the dwell window ends. */
    private static final String DWELL_END_KEY = "dwellEndTick";

    @Override
    public EventKind kind() {
        return EventKind.MERCHANT;
    }

    @Override
    public void onTrigger(EncounterContext ctx) {
        BlockPos center = ctx.windowPoint();
        for (Group group : ctx.spec().groups()) {
            ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), group, center);
        }
        ctx.instance().behaviourData().putLong(DWELL_END_KEY, ctx.gameTick() + DWELL_TICKS);
    }

    @Override
    public TickResult onTick(EncounterContext ctx) {
        List<Entity> tracked = ctx.spawn().trackedEntities(ctx.level(), ctx.instance());
        boolean allGone = tracked.isEmpty() || tracked.stream().noneMatch(Entity::isAlive);
        if (allGone) {
            return TickResult.RESOLVED;
        }

        long dwellEnd = ctx.instance().behaviourData().contains(DWELL_END_KEY)
                ? ctx.instance().behaviourData().getLong(DWELL_END_KEY)
                : ctx.instance().triggeredTick() + DWELL_TICKS;
        if (ctx.gameTick() >= dwellEnd) {
            return TickResult.RESOLVED;
        }

        if (ctx.gameTick() - ctx.instance().triggeredTick() > ctx.config().activeTimeoutTicks) {
            return TickResult.EXPIRED;
        }
        return TickResult.CONTINUE;
    }

    @Override
    public void onCleanup(EncounterContext ctx) {
        // Clean despawn of any traders still standing at dwell-end / expiry.
        ctx.spawn().despawnTracked(ctx.level(), ctx.instance());
    }
}
