package io.github.connerkward.caravanencounters.archetype;

import io.github.connerkward.caravanencounters.engine.EncounterInstance;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * Spawning + entity-lifecycle utilities shared by the archetype behaviours. Every entity it spawns
 * is tagged with the mod id and the owning instance id, added to the instance's tracked set, and
 * placed on valid ground. It NEVER loads a chunk — a spawn whose target column is in an unloaded
 * chunk is skipped.
 */
public interface SpawnHelper {

    /**
     * Spawn one {@link Group} (resolving {@code idOrTag}, applying its SNBT, scaling the count by the
     * party size up to the per-encounter cap) near {@code center}, offset off the road centreline.
     * Hostile spawns inside a node exclusion radius are skipped (caller should re-roll or not fire).
     * Returns the spawned entities (already tagged + tracked on {@code instance}).
     */
    List<Entity> spawnGroup(ServerLevel level, EncounterInstance instance, Group group, BlockPos center);

    /** Tag an externally-created entity with the mod id + instance id and track it on the instance. */
    void tag(ServerLevel level, EncounterInstance instance, Entity entity);

    /**
     * Detach an entity from mod ownership: clear its tag and stop tracking it on the instance. Used
     * when an encounter intentionally leaves an entity alive in the world (e.g. a freed Rescue
     * captive), so it no longer reads as an orphaned mod entity.
     */
    void untag(ServerLevel level, EncounterInstance instance, Entity entity);

    /** True if {@code pos} is within the configured node exclusion radius of a VILLAGE/INN node. */
    boolean isInsideNodeExclusion(ServerLevel level, BlockPos pos);

    /** Highest solid ground near {@code near} without loading chunks; empty if the column is unloaded. */
    BlockPos findGround(ServerLevel level, BlockPos near);

    /** Resolve the instance's tracked UUIDs to currently-loaded entities. */
    List<Entity> trackedEntities(ServerLevel level, EncounterInstance instance);

    /** Remove (discard) every tracked entity of the instance; used on cleanup/expiry. */
    void despawnTracked(ServerLevel level, EncounterInstance instance);

    /** Party-size scaling: {@code base} scaled by {@code partySize}, clamped to the per-encounter cap. */
    int scaledCount(int base, int partySize);
}
