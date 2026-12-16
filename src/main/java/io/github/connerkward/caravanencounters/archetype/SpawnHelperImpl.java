package io.github.connerkward.caravanencounters.archetype;

import io.github.connerkward.caravanencounters.config.EncountersConfig;
import io.github.connerkward.caravanencounters.engine.EncounterInstance;
import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.graph.NodeInfo;
import io.github.connerkward.caravanencounters.spec.Group;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Default {@link SpawnHelper}. Every spawned entity is tagged with the mod id + owning instance id,
 * tracked on the instance, placed on loaded ground, and counted against the per-encounter cap.
 * Hostiles are never spawned inside a node exclusion radius. No chunk is ever loaded.
 */
public final class SpawnHelperImpl implements SpawnHelper {

    public static final String MOD_ID = "tradewind_caravan_encounters";
    public static final String TAG_INSTANCE = "caravanencounters_instance";
    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/spawn");

    private final EncountersConfig config;
    private final GraphSource graph;
    private final RandomSource rng;

    public SpawnHelperImpl(EncountersConfig config, GraphSource graph, RandomSource rng) {
        this.config = config;
        this.graph = graph;
        this.rng = rng;
    }

    @Override
    public List<Entity> spawnGroup(ServerLevel level, EncounterInstance instance, Group group, BlockPos center) {
        List<Entity> out = new ArrayList<>();
        if (group == null || group.idOrTag() == null) return out;

        int desired = group.countMin() + (group.countMax() > group.countMin()
                ? rng.nextInt(group.countMax() - group.countMin() + 1) : 0);
        int count = scaledCount(desired, instance.partySizeAtTrigger());
        int remaining = Math.max(0, config.perEncounterEntityCap - instance.spawnedEntities().size());
        count = Math.min(count, remaining);
        if (count <= 0) return out;

        String nbtStr = group.nbt().isEmpty() ? null : group.nbt().get(rng.nextInt(group.nbt().size()));

        for (int i = 0; i < count; i++) {
            Entity e = createOne(level, group.idOrTag(), nbtStr);
            if (e == null) continue;

            BlockPos target = findGround(level, offset(center));
            if (target == null) continue; // unloaded column — skip, never load a chunk
            if (e instanceof Enemy && isInsideNodeExclusion(level, target)) {
                e.discard();
                continue; // hostile inside exclusion — do not fire here
            }
            e.moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5,
                    rng.nextFloat() * 360f, 0f);
            // Like vanilla /summon: finalize (default gear, difficulty) only when the spec gave no NBT, so a
            // spec's HandItems/ArmorItems are not overwritten by the mob's default equipment.
            if (nbtStr == null && e instanceof Mob mob) {
                try {
                    EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(target), MobSpawnType.EVENT, null);
                } catch (Exception ignored) {
                    // a mob that rejects finalizeSpawn still spawns with its loaded state
                }
            }
            tag(level, instance, e);
            if (level.addFreshEntity(e)) {
                out.add(e);
            }
        }
        return out;
    }

    private Entity createOne(ServerLevel level, String idOrTag, String nbtStr) {
        EntityType<?> type = resolveType(idOrTag);
        if (type == null) {
            LOG.warn("Unknown entity id/tag '{}' — skipping", idOrTag);
            return null;
        }
        ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        CompoundTag tag = nbtStr == null ? new CompoundTag() : LegacyEntityNbt.upgrade(nbtStr, typeId);
        tag.putString("id", typeId.toString());
        try {
            return EntityType.loadEntityRecursive(tag, level, java.util.function.Function.identity());
        } catch (Exception ex) {
            LOG.warn("Failed to build '{}': {}", idOrTag, ex.toString());
            return null;
        }
    }

    private EntityType<?> resolveType(String idOrTag) {
        if (idOrTag.startsWith("#")) {
            ResourceLocation rl = ResourceLocation.tryParse(idOrTag.substring(1));
            if (rl == null) return null;
            TagKey<EntityType<?>> key = TagKey.create(Registries.ENTITY_TYPE, rl);
            var opt = BuiltInRegistries.ENTITY_TYPE.getTag(key);
            if (opt.isPresent() && opt.get().size() > 0) {
                return opt.get().get(rng.nextInt(opt.get().size())).value();
            }
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(idOrTag);
        if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) return null;
        return BuiltInRegistries.ENTITY_TYPE.get(rl);
    }

    private BlockPos offset(BlockPos center) {
        double ang = rng.nextDouble() * Math.PI * 2;
        int r = config.spawnOffset;
        int dx = (int) Math.round(Math.cos(ang) * r);
        int dz = (int) Math.round(Math.sin(ang) * r);
        return center.offset(dx, 0, dz);
    }

    @Override
    public void tag(ServerLevel level, EncounterInstance instance, Entity entity) {
        CompoundTag pd = entity.getPersistentData();
        pd.putString(TAG_INSTANCE, instance.instanceId().toString());
        pd.putString(MOD_ID, "1");
        instance.addSpawned(entity.getUUID());
    }

    @Override
    public void untag(ServerLevel level, EncounterInstance instance, Entity entity) {
        instance.spawnedEntities().remove(entity.getUUID());
        CompoundTag pd = entity.getPersistentData();
        pd.remove(TAG_INSTANCE);
        pd.remove(MOD_ID);
    }

    @Override
    public boolean isInsideNodeExclusion(ServerLevel level, BlockPos pos) {
        double r = config.nodeExclusionRadius;
        double r2 = r * r;
        for (NodeInfo n : graph.nodes()) {
            String t = n.type() == null ? "" : n.type().toUpperCase(java.util.Locale.ROOT);
            if (t.equals("VILLAGE") || t.equals("INN")) {
                if (n.pos().distSqr(pos) <= r2) return true;
            }
        }
        return false;
    }

    @Override
    public BlockPos findGround(ServerLevel level, BlockPos near) {
        if (!level.hasChunkAt(near)) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, near.getX(), near.getZ());
        return new BlockPos(near.getX(), y, near.getZ());
    }

    @Override
    public List<Entity> trackedEntities(ServerLevel level, EncounterInstance instance) {
        List<Entity> out = new ArrayList<>();
        for (UUID id : instance.spawnedEntities()) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive()) out.add(e);
        }
        return out;
    }

    @Override
    public void despawnTracked(ServerLevel level, EncounterInstance instance) {
        for (UUID id : instance.spawnedEntities()) {
            Entity e = level.getEntity(id);
            if (e != null && !(e instanceof net.minecraft.world.entity.player.Player)) {
                e.discard();
            }
        }
    }

    @Override
    public int scaledCount(int base, int partySize) {
        int scaled = base + Math.max(0, partySize - 1);
        return Math.max(0, Math.min(config.perEncounterEntityCap, scaled));
    }

    public static boolean isTagged(Entity e, UUID instanceId) {
        CompoundTag pd = e.getPersistentData();
        return pd.contains(TAG_INSTANCE) && pd.getString(TAG_INSTANCE).equals(instanceId.toString());
    }

    public static boolean isModEntity(Entity e) {
        return e.getPersistentData().contains(TAG_INSTANCE);
    }

    public static Optional<UUID> instanceOf(Entity e) {
        CompoundTag pd = e.getPersistentData();
        if (!pd.contains(TAG_INSTANCE)) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(pd.getString(TAG_INSTANCE)));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }
}
