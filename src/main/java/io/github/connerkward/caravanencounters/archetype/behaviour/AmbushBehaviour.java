package io.github.connerkward.caravanencounters.archetype.behaviour;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.EncounterContext;
import io.github.connerkward.caravanencounters.engine.TickResult;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import java.util.List;

/**
 * AMBUSH: spawn every {@link Group} in the spec at the trigger window and, if a party member is
 * nearby, make the spawned hostiles target the nearest one. Covers both "pure ambush" specs and
 * default-corpus specs that happen to be tagged AMBUSH (e.g. a zombie-villager pack) — no
 * special-casing is needed since every group is simply spawned.
 *
 * <p>Resolved once every tracked entity is dead or gone; expires if the fight runs past
 * {@code activeTimeoutTicks}. Stateless — all per-instance bookkeeping lives on the
 * {@code EncounterInstance} itself (its {@code triggeredTick}/{@code spawnedEntities}).
 *
 * <p>Sonnet · Claude Code · local
 */
public final class AmbushBehaviour implements ArchetypeBehaviour {

    @Override
    public EventKind kind() {
        return EventKind.AMBUSH;
    }

    @Override
    public void onTrigger(EncounterContext ctx) {
        BlockPos center = ctx.windowPoint();
        ServerPlayer nearest = nearestPlayer(ctx, center);
        for (Group group : ctx.spec().groups()) {
            List<Entity> spawned = ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), group, center);
            if (nearest == null) {
                continue;
            }
            for (Entity e : spawned) {
                if (e instanceof Mob mob && mob.isAlive()) {
                    mob.setTarget(nearest);
                }
            }
        }
    }

    @Override
    public TickResult onTick(EncounterContext ctx) {
        List<Entity> tracked = ctx.spawn().trackedEntities(ctx.level(), ctx.instance());
        boolean allGone = tracked.isEmpty() || tracked.stream().noneMatch(Entity::isAlive);
        if (allGone) {
            return TickResult.RESOLVED;
        }
        if (ctx.gameTick() - ctx.instance().triggeredTick() > ctx.config().activeTimeoutTicks) {
            return TickResult.EXPIRED;
        }
        return TickResult.CONTINUE;
    }

    @Override
    public void onCleanup(EncounterContext ctx) {
        // RESOLVED: the hostiles are already dead, so this is a no-op. EXPIRED: removes stragglers.
        ctx.spawn().despawnTracked(ctx.level(), ctx.instance());
    }

    private static ServerPlayer nearestPlayer(EncounterContext ctx, BlockPos center) {
        ServerPlayer best = null;
        double bestDistSqr = Double.MAX_VALUE;
        for (ServerPlayer p : ctx.party()) {
            if (p == null || !p.isAlive()) {
                continue;
            }
            double d = p.blockPosition().distSqr(center);
            if (d < bestDistSqr) {
                bestDistSqr = d;
                best = p;
            }
        }
        return best;
    }
}
