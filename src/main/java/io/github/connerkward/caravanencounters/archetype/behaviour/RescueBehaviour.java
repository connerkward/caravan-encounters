package io.github.connerkward.caravanencounters.archetype.behaviour;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.EncounterContext;
import io.github.connerkward.caravanencounters.engine.TickResult;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * RESCUE: spawn a captive plus guard hostiles near the window; once every guard is dead or gone,
 * free the captive. The captive is the spec's first group that looks non-hostile (its
 * {@code idOrTag} mentions "villager"/"trader" but not "zombie"); every other group is a guard. If
 * the spec is too sparse to identify one (no groups, or every group reads as hostile), a plain
 * villager is spawned as a sensible default captive and every spec group becomes a guard.
 *
 * <p>Resolved once the guards are cleared and the captive is freed; expires on timeout.
 * <b>Critical:</b> on EXPIRED the captive must be removed along with the guards (a half-rescued
 * captive should not linger forever) — on RESOLVED the captive must be left alone (it just got
 * freed). Rather than depend on engine call-ordering between setting the instance phase and
 * invoking {@link #onCleanup}, this behaviour records its own "rescued" flag in
 * {@code behaviourData} the moment it frees the captive, and {@code onCleanup} branches on that
 * flag — self-contained and correct regardless of when the engine calls cleanup relative to phase.
 *
 * <p>Sonnet · Claude Code · local
 */
public final class RescueBehaviour implements ArchetypeBehaviour {

    /** behaviourData key: the captive's UUID (also present in instance.spawnedEntities()). */
    private static final String CAPTIVE_KEY = "captiveId";

    /** behaviourData key: set true once the captive has actually been freed (guards cleared). */
    private static final String RESCUED_KEY = "rescued";

    @Override
    public EventKind kind() {
        return EventKind.RESCUE;
    }

    @Override
    public void onTrigger(EncounterContext ctx) {
        BlockPos center = ctx.windowPoint();
        List<Group> groups = ctx.spec().groups();

        Group captiveGroup = groups.stream().filter(RescueBehaviour::looksNonHostile).findFirst().orElse(null);
        List<Group> guardGroups = new ArrayList<>(groups);

        Entity captive = null;
        if (captiveGroup != null) {
            guardGroups.remove(captiveGroup);
            List<Entity> spawned = ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), captiveGroup, center);
            if (!spawned.isEmpty()) {
                captive = spawned.get(0);
            }
        }
        if (captive == null) {
            // Sparse/hostile-only spec: fall back to a plain villager captive and treat every
            // spec group (if any) as a guard.
            captive = spawnDefaultCaptive(ctx, center);
            guardGroups = new ArrayList<>(groups);
        }

        if (captive != null) {
            ctx.instance().behaviourData().putUUID(CAPTIVE_KEY, captive.getUUID());
        }
        for (Group guardGroup : guardGroups) {
            ctx.spawn().spawnGroup(ctx.level(), ctx.instance(), guardGroup, center);
        }
    }

    @Override
    public TickResult onTick(EncounterContext ctx) {
        if (ctx.gameTick() - ctx.instance().triggeredTick() > ctx.config().activeTimeoutTicks) {
            return TickResult.EXPIRED;
        }

        CompoundTag data = ctx.instance().behaviourData();
        UUID captiveId = data.contains(CAPTIVE_KEY) ? data.getUUID(CAPTIVE_KEY) : null;

        List<Entity> tracked = ctx.spawn().trackedEntities(ctx.level(), ctx.instance());
        boolean anyGuardAlive = tracked.stream()
                .anyMatch(e -> e != null && e.isAlive() && (captiveId == null || !e.getUUID().equals(captiveId)));
        if (anyGuardAlive) {
            return TickResult.CONTINUE;
        }

        if (captiveId != null) {
            tracked.stream()
                    .filter(e -> e != null && e.isAlive() && e.getUUID().equals(captiveId))
                    .findFirst()
                    .ifPresent(RescueBehaviour::freeCaptive);
        }
        ctx.instance().behaviourData().putBoolean(RESCUED_KEY, true);
        return TickResult.RESOLVED;
    }

    @Override
    public void onCleanup(EncounterContext ctx) {
        boolean rescued = ctx.instance().behaviourData().getBoolean(RESCUED_KEY);
        if (rescued) {
            // Captive was freed and should remain in the world; the guards are already dead.
            // Detach the captive from mod ownership so it does not read as an orphaned tagged entity.
            CompoundTag data = ctx.instance().behaviourData();
            UUID captiveId = data.contains(CAPTIVE_KEY) ? data.getUUID(CAPTIVE_KEY) : null;
            if (captiveId != null) {
                Entity captive = ctx.level().getEntity(captiveId);
                if (captive != null) ctx.spawn().untag(ctx.level(), ctx.instance(), captive);
            }
            return;
        }
        // Expired (guards never cleared, or the captive was never freed) — remove captive AND
        // guards together. The captive's UUID is in instance.spawnedEntities() (added by
        // spawn.spawnGroup()/spawn.tag() in onTrigger), so despawnTracked covers both.
        ctx.spawn().despawnTracked(ctx.level(), ctx.instance());
    }

    private static boolean looksNonHostile(Group g) {
        String id = g.idOrTag() == null ? "" : g.idOrTag().toLowerCase(Locale.ROOT);
        if (id.contains("zombie")) {
            return false;
        }
        return id.contains("villager") || id.contains("trader");
    }

    private static void freeCaptive(Entity captive) {
        if (captive instanceof Mob mob) {
            mob.setTarget(null);
        }
        captive.setCustomName(Component.literal("Rescued"));
        captive.setCustomNameVisible(true);
    }

    private static Entity spawnDefaultCaptive(EncounterContext ctx, BlockPos center) {
        if (ctx.spawn().isInsideNodeExclusion(ctx.level(), center)) {
            return null;
        }
        Entity captive = EntityType.VILLAGER.create(ctx.level());
        if (captive == null) {
            return null;
        }
        BlockPos ground = ctx.spawn().findGround(ctx.level(), center);
        BlockPos at = ground != null ? ground : center;
        captive.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        if (!ctx.level().addFreshEntity(captive)) {
            return null;
        }
        ctx.spawn().tag(ctx.level(), ctx.instance(), captive);
        return captive;
    }
}
