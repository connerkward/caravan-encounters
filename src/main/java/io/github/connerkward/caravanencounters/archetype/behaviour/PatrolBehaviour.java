package io.github.connerkward.caravanencounters.archetype.behaviour;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.EncounterContext;
import io.github.connerkward.caravanencounters.engine.TickResult;
import io.github.connerkward.caravanencounters.graph.EdgeInfo;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;

import java.util.List;
import java.util.Optional;

/**
 * PATROL: spawn the patrol group at the window, then walk it along the edge polyline away from the
 * trigger point toward the edge's far end (increasing arc-length), one {@code onTick} step at a
 * time. Covers default-corpus "action" specs tagged PATROL (e.g. an iron-golem-vs-pillagers escort)
 * the same way — just a group that walks the edge; no special-casing needed.
 *
 * <p>Resolved when the group reaches the far end of the edge OR every tracked member is dead/gone;
 * expires if it takes longer than {@code activeTimeoutTicks}. The walked-so-far arc position is
 * persisted in {@code behaviourData} so it survives a restart mid-patrol.
 *
 * <p>Sonnet · Claude Code · local
 */
public final class PatrolBehaviour implements ArchetypeBehaviour {

    /** behaviourData key: arc-length position along the edge the patrol has reached (blocks). */
    private static final String ARC_POS_KEY = "arcPos";

    /** Approximate walking pace: blocks advanced per *game* tick (~4 blocks/sec at nav speed 1.0). */
    private static final double BLOCKS_PER_GAME_TICK = 0.2;

    /** Speed modifier passed to {@link PathNavigation#moveTo(double, double, double, double)}. */
    private static final double NAV_SPEED = 1.0;

    @Override
    public EventKind kind() {
        return EventKind.PATROL;
    }

    @Override
    public void onTrigger(EncounterContext ctx) {
        BlockPos center = ctx.windowPoint();
        for (Group group : ctx.spec().groups()) {
            ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), group, center);
        }
        ctx.instance().behaviourData().putDouble(ARC_POS_KEY, ctx.instance().triggerDist());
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

        double edgeLength = ctx.graph().edge(ctx.instance().edgeId())
                .map(EdgeInfo::lengthBlocks)
                .orElse(Double.MAX_VALUE);

        double arcPos = ctx.instance().behaviourData().contains(ARC_POS_KEY)
                ? ctx.instance().behaviourData().getDouble(ARC_POS_KEY)
                : ctx.instance().triggerDist();
        double step = BLOCKS_PER_GAME_TICK * Math.max(1, ctx.config().triggerCheckIntervalTicks);
        double nextArcPos = Math.min(arcPos + step, edgeLength);
        ctx.instance().behaviourData().putDouble(ARC_POS_KEY, nextArcPos);

        Optional<BlockPos> waypoint = ctx.pointAt(nextArcPos);
        if (waypoint.isPresent()) {
            advanceTowards(tracked, waypoint.get());
        }

        if (nextArcPos >= edgeLength) {
            return TickResult.RESOLVED;
        }
        return TickResult.CONTINUE;
    }

    @Override
    public void onCleanup(EncounterContext ctx) {
        ctx.spawn().despawnTracked(ctx.level(), ctx.instance());
    }

    private static void advanceTowards(List<Entity> tracked, BlockPos target) {
        double x = target.getX() + 0.5;
        double y = target.getY();
        double z = target.getZ() + 0.5;
        for (Entity e : tracked) {
            if (e == null || !e.isAlive()) {
                continue;
            }
            if (!(e instanceof Mob mob)) {
                continue;
            }
            PathNavigation nav = mob.getNavigation();
            if (nav != null) {
                nav.moveTo(x, y, z, NAV_SPEED);
            } else {
                // No navigation available on this mob type — fall back to a small teleport-nudge.
                // Safe because the waypoint is only one step ahead of the mob's current position.
                mob.teleportTo(x, y, z);
            }
        }
    }
}
