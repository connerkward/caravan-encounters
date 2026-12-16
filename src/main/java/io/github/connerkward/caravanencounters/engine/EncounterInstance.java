package io.github.connerkward.caravanencounters.engine;

import io.github.connerkward.caravanencounters.spec.EventKind;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One live (or persisted) encounter: a window on an edge and its lifecycle state. Every spawned
 * entity's UUID is tracked here so cleanup can remove exactly the mod's entities and the soak test
 * can assert zero orphans. Round-trips through NBT so instances survive restart.
 */
public final class EncounterInstance {

    private final UUID instanceId;
    private final String specId;
    private final EventKind kind;
    private final String edgeId;
    private final double windowStartDist;
    private final double windowEndDist;
    private double triggerDist;
    private BlockPos triggerPos;
    private EncounterPhase phase;
    private long armedTick;
    private long triggeredTick;
    private int partySizeAtTrigger;
    private final Set<UUID> spawnedEntities = new HashSet<>();
    /** Free-form per-archetype scratch (e.g. captive UUID, merchant dwell end), persisted with the instance. */
    private final CompoundTag behaviourData = new CompoundTag();

    public EncounterInstance(UUID instanceId, String specId, EventKind kind, String edgeId,
                             double windowStartDist, double windowEndDist, double triggerDist,
                             BlockPos triggerPos, long armedTick) {
        this.instanceId = instanceId;
        this.specId = specId;
        this.kind = kind;
        this.edgeId = edgeId;
        this.windowStartDist = windowStartDist;
        this.windowEndDist = windowEndDist;
        this.triggerDist = triggerDist;
        this.triggerPos = triggerPos;
        this.phase = EncounterPhase.ARMED;
        this.armedTick = armedTick;
    }

    public UUID instanceId() { return instanceId; }
    public String specId() { return specId; }
    public EventKind kind() { return kind; }
    public String edgeId() { return edgeId; }
    public double windowStartDist() { return windowStartDist; }
    public double windowEndDist() { return windowEndDist; }
    public double triggerDist() { return triggerDist; }
    public void setTriggerDist(double d) { this.triggerDist = d; }
    public BlockPos triggerPos() { return triggerPos; }
    public void setTriggerPos(BlockPos p) { this.triggerPos = p; }
    public EncounterPhase phase() { return phase; }
    public void setPhase(EncounterPhase p) { this.phase = p; }
    public long armedTick() { return armedTick; }
    public long triggeredTick() { return triggeredTick; }
    public void setTriggeredTick(long t) { this.triggeredTick = t; }
    public int partySizeAtTrigger() { return partySizeAtTrigger; }
    public void setPartySizeAtTrigger(int n) { this.partySizeAtTrigger = n; }
    public Set<UUID> spawnedEntities() { return spawnedEntities; }
    public void addSpawned(UUID id) { spawnedEntities.add(id); }
    public CompoundTag behaviourData() { return behaviourData; }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("instanceId", instanceId);
        t.putString("specId", specId);
        t.putString("kind", kind.name());
        t.putString("edgeId", edgeId);
        t.putDouble("windowStart", windowStartDist);
        t.putDouble("windowEnd", windowEndDist);
        t.putDouble("triggerDist", triggerDist);
        if (triggerPos != null) t.put("triggerPos", NbtUtils.writeBlockPos(triggerPos));
        t.putString("phase", phase.name());
        t.putLong("armedTick", armedTick);
        t.putLong("triggeredTick", triggeredTick);
        t.putInt("partySize", partySizeAtTrigger);
        ListTag ids = new ListTag();
        for (UUID u : spawnedEntities) ids.add(NbtUtils.createUUID(u));
        t.put("spawned", ids);
        t.put("behaviourData", behaviourData.copy());
        return t;
    }

    public static EncounterInstance load(CompoundTag t) {
        BlockPos pos = NbtUtils.readBlockPos(t, "triggerPos").orElse(null);
        EncounterInstance e = new EncounterInstance(
                t.getUUID("instanceId"),
                t.getString("specId"),
                EventKind.parse(t.getString("kind")),
                t.getString("edgeId"),
                t.getDouble("windowStart"),
                t.getDouble("windowEnd"),
                t.getDouble("triggerDist"),
                pos,
                t.getLong("armedTick"));
        e.phase = EncounterPhase.valueOf(t.getString("phase"));
        e.triggeredTick = t.getLong("triggeredTick");
        e.partySizeAtTrigger = t.getInt("partySize");
        ListTag ids = t.getList("spawned", Tag.TAG_INT_ARRAY);
        for (Tag tag : ids) e.spawnedEntities.add(NbtUtils.loadUUID(tag));
        e.behaviourData.merge(t.getCompound("behaviourData"));
        return e;
    }
}
