package io.github.connerkward.caravanencounters.persistence;

import io.github.connerkward.caravanencounters.engine.EncounterInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persisted engine state: armed windows, live instances, and the three cooldown tables. Survives
 * save/stop/start so encounters, cooldowns and in-progress instances resume.
 */
public final class EncounterState extends SavedData {

    public static final String NAME = "tradewind_caravan_encounters";

    public record Window(String edgeId, double triggerDist, BlockPos triggerPos) {}

    /**
     * A spec armed for one player (the first-contract encounters): fires when that player comes within
     * {@code triggerRadius} of {@code pos}, ignoring the ambient cooldowns and the category roll. {@code edgeId}
     * is the road/sea edge it was armed on, or empty when armed at a bare position; {@code family} is the ship
     * family the caller named (empty = detect from the player's vehicle at fire time).
     */
    public record PlayerArm(UUID player, String specId, String edgeId, double dist, BlockPos pos,
                            String family, long armedTick, long expiresTick) {}

    private final Map<String, Window> windows = new HashMap<>();
    private final List<EncounterInstance> instances = new ArrayList<>();
    private final Map<String, Long> edgeCooldown = new HashMap<>();
    private final Map<String, Long> nodeCooldown = new HashMap<>();
    private final Map<UUID, Long> playerCooldown = new HashMap<>();
    private final List<PlayerArm> playerArms = new ArrayList<>();

    public EncounterState() {}

    public Map<String, Window> windows() { return windows; }
    public List<EncounterInstance> instances() { return instances; }
    public Map<String, Long> edgeCooldown() { return edgeCooldown; }
    public Map<String, Long> nodeCooldown() { return nodeCooldown; }
    public Map<UUID, Long> playerCooldown() { return playerCooldown; }
    public List<PlayerArm> playerArms() { return playerArms; }

    public static EncounterState load(CompoundTag t, HolderLookup.Provider registries) {
        EncounterState s = new EncounterState();
        ListTag ws = t.getList("windows", Tag.TAG_COMPOUND);
        for (Tag tag : ws) {
            CompoundTag c = (CompoundTag) tag;
            BlockPos pos = NbtUtils.readBlockPos(c, "pos").orElse(BlockPos.ZERO);
            s.windows.put(c.getString("edgeId"), new Window(c.getString("edgeId"), c.getDouble("dist"), pos));
        }
        ListTag is = t.getList("instances", Tag.TAG_COMPOUND);
        for (Tag tag : is) {
            s.instances.add(EncounterInstance.load((CompoundTag) tag));
        }
        CompoundTag ec = t.getCompound("edgeCooldown");
        for (String k : ec.getAllKeys()) s.edgeCooldown.put(k, ec.getLong(k));
        CompoundTag nc = t.getCompound("nodeCooldown");
        for (String k : nc.getAllKeys()) s.nodeCooldown.put(k, nc.getLong(k));
        ListTag pc = t.getList("playerCooldown", Tag.TAG_COMPOUND);
        for (Tag tag : pc) {
            CompoundTag c = (CompoundTag) tag;
            s.playerCooldown.put(c.getUUID("id"), c.getLong("until"));
        }
        ListTag pa = t.getList("playerArms", Tag.TAG_COMPOUND);
        for (Tag tag : pa) {
            CompoundTag c = (CompoundTag) tag;
            s.playerArms.add(new PlayerArm(c.getUUID("player"), c.getString("spec"), c.getString("edge"),
                    c.getDouble("dist"), NbtUtils.readBlockPos(c, "pos").orElse(BlockPos.ZERO), c.getString("family"),
                    c.getLong("armed"), c.getLong("expires")));
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider registries) {
        ListTag ws = new ListTag();
        for (Window w : windows.values()) {
            CompoundTag c = new CompoundTag();
            c.putString("edgeId", w.edgeId());
            c.putDouble("dist", w.triggerDist());
            c.put("pos", NbtUtils.writeBlockPos(w.triggerPos()));
            ws.add(c);
        }
        t.put("windows", ws);
        ListTag is = new ListTag();
        for (EncounterInstance i : instances) is.add(i.save());
        t.put("instances", is);
        CompoundTag ec = new CompoundTag();
        edgeCooldown.forEach(ec::putLong);
        t.put("edgeCooldown", ec);
        CompoundTag nc = new CompoundTag();
        nodeCooldown.forEach(nc::putLong);
        t.put("nodeCooldown", nc);
        ListTag pc = new ListTag();
        playerCooldown.forEach((id, until) -> {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", id);
            c.putLong("until", until);
            pc.add(c);
        });
        t.put("playerCooldown", pc);
        ListTag pa = new ListTag();
        for (PlayerArm a : playerArms) {
            CompoundTag c = new CompoundTag();
            c.putUUID("player", a.player());
            c.putString("spec", a.specId());
            c.putString("edge", a.edgeId() == null ? "" : a.edgeId());
            c.putDouble("dist", a.dist());
            c.put("pos", NbtUtils.writeBlockPos(a.pos()));
            c.putString("family", a.family() == null ? "" : a.family());
            c.putLong("armed", a.armedTick());
            c.putLong("expires", a.expiresTick());
            pa.add(c);
        }
        t.put("playerArms", pa);
        return t;
    }
}
