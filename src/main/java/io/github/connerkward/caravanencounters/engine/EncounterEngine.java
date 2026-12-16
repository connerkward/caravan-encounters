package io.github.connerkward.caravanencounters.engine;

import io.github.connerkward.caravanencounters.archetype.ArchetypeBehaviour;
import io.github.connerkward.caravanencounters.archetype.BehaviourRegistry;
import io.github.connerkward.caravanencounters.archetype.EncounterContextImpl;
import io.github.connerkward.caravanencounters.archetype.SpawnHelper;
import io.github.connerkward.caravanencounters.config.EncountersConfig;
import io.github.connerkward.caravanencounters.graph.EdgeInfo;
import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.persistence.EncounterState;
import io.github.connerkward.caravanencounters.spec.EncounterCategory;
import io.github.connerkward.caravanencounters.spec.EncounterSpec;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.ScenePart;
import io.github.connerkward.caravanencounters.spec.SpecRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The trigger/lifecycle engine. Arms a window on each eligible edge (a point in the middle 25–75%
 * of arc length), triggers when a party projects into the window (chunk-loaded only), dispatches the
 * lifecycle to the matching {@link ArchetypeBehaviour}, and enforces the three cooldowns + the
 * concurrency cap. Never loads a chunk.
 */
public final class EncounterEngine {

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/engine");

    private final ServerLevel level;
    private final GraphSource graph;
    private final SpecRegistry specs;
    private final EncountersConfig config;
    private final BehaviourRegistry behaviours;
    private final SpawnHelper spawn;
    private final EncounterState state;
    private final RandomSource rng;

    private long lastSweepTick = 0;
    private static final int SWEEP_INTERVAL = 200;

    public EncounterEngine(ServerLevel level, GraphSource graph, SpecRegistry specs, EncountersConfig config,
                           BehaviourRegistry behaviours, SpawnHelper spawn, EncounterState state) {
        this.level = level;
        this.graph = graph;
        this.specs = specs;
        this.config = config;
        this.behaviours = behaviours;
        this.spawn = spawn;
        this.state = state;
        this.rng = level.getRandom();
    }

    // -------- arming --------

    /** Fork/mock arming callback. Arms a window on the edge if eligible. */
    public void onPathReady(String edgeId, boolean backfilled) {
        armEdge(edgeId);
    }

    private boolean armEdge(String edgeId) {
        if (state.windows().containsKey(edgeId)) return false;
        if (hasActiveOnEdge(edgeId)) return false;
        long now = level.getGameTime();
        if (cooldownActive(state.edgeCooldown(), edgeId, now)) return false;
        Optional<EdgeInfo> eo = graph.edge(edgeId);
        if (eo.isEmpty()) return false;
        EdgeInfo e = eo.get();
        if (e.lengthBlocks() < config.minEdgeLength) return false;
        // node cooldowns block arming too
        if (cooldownActive(state.nodeCooldown(), e.nodeAId(), now)
                || cooldownActive(state.nodeCooldown(), e.nodeBId(), now)) return false;

        double lo = e.lengthBlocks() * config.windowStartFrac;
        double hi = e.lengthBlocks() * config.windowEndFrac;
        double dist = lo + rng.nextDouble() * Math.max(0.0, hi - lo);
        Optional<BlockPos> pt = graph.pointAt(edgeId, dist);
        if (pt.isEmpty()) return false;
        state.windows().put(edgeId, new EncounterState.Window(edgeId, dist, pt.get()));
        state.setDirty();
        LOG.debug("Armed window on edge {} at dist {} (backfill varies)", edgeId, (int) dist);
        return true;
    }

    /** Force-arm for testing. */
    public boolean armWindowForce(String edgeId) {
        state.windows().remove(edgeId);
        return armEdge(edgeId);
    }

    // -------- per-tick --------

    public void tick() {
        long now = level.getGameTime();
        if (now % config.triggerCheckIntervalTicks != 0) {
            // still advance active instances only on the interval; cheap guard
            return;
        }
        // periodic sweep to arm eligible edges (covers real/backfilled edges + re-arm after cooldown)
        if (now - lastSweepTick >= SWEEP_INTERVAL) {
            lastSweepTick = now;
            for (EdgeInfo e : graph.edges()) armEdge(e.id());
        }
        checkTriggers(now);
        checkPlayerArms(now);
        tickActive(now);
    }

    private void checkTriggers(long now) {
        if (state.windows().isEmpty()) return;
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;

        Iterator<EncounterState.Window> it = state.windows().values().iterator();
        List<String> consumed = new ArrayList<>();
        while (it.hasNext()) {
            if (activeCount() >= config.maxConcurrentActive) break;
            EncounterState.Window w = it.next();
            if (hasActiveOnEdge(w.edgeId())) continue;

            BlockPos wp = w.triggerPos();
            // chunk-loaded guard: if the window column is not loaded, no player is near it anyway,
            // and we never touch the world here.
            List<ServerPlayer> party = new ArrayList<>();
            boolean anyInTrigger = false;
            for (ServerPlayer p : players) {
                double d2 = p.blockPosition().distSqr(wp);
                if (d2 <= (double) config.triggerRadius * config.triggerRadius) anyInTrigger = true;
                if (d2 <= (double) config.partyRadius * config.partyRadius) party.add(p);
            }
            if (!anyInTrigger || party.isEmpty()) continue;

            Optional<EdgeInfo> eo = graph.edge(w.edgeId());
            if (eo.isEmpty()) { consumed.add(w.edgeId()); continue; }
            EdgeInfo e = eo.get();

            if (cooldownActive(state.edgeCooldown(), w.edgeId(), now)) continue;
            if (cooldownActive(state.nodeCooldown(), e.nodeAId(), now)
                    || cooldownActive(state.nodeCooldown(), e.nodeBId(), now)) continue;
            boolean allPartyOnCooldown = true;
            for (ServerPlayer p : party) {
                if (!cooldownActive(state.playerCooldown(), p.getUUID(), now)) { allPartyOnCooldown = false; break; }
            }
            if (allPartyOnCooldown) continue;

            Optional<EncounterSpec> specOpt = pickEligibleSpec(w);
            if (specOpt.isEmpty()) continue;
            EncounterSpec spec = specOpt.get();

            // set cooldowns on trigger (both the consumed window and a fired encounter)
            setCooldowns(e, party, now);
            consumed.add(w.edgeId());

            if (spec.eventType() == EventKind.NONE) {
                LOG.debug("'Nothing' encounter consumed window on edge {}", w.edgeId());
                continue; // spawns nothing; edge now on cooldown
            }

            EncounterInstance inst = new EncounterInstance(UUID.randomUUID(), spec.id(), spec.eventType(),
                    w.edgeId(), w.triggerDist(), w.triggerDist(), w.triggerDist(), wp, now);
            inst.setTriggeredTick(now);
            inst.setPartySizeAtTrigger(party.size());
            inst.setPhase(EncounterPhase.TRIGGERED);

            ArchetypeBehaviour behaviour = behaviours.forKind(spec.eventType());
            if (behaviour == null) {
                LOG.debug("No behaviour for kind {} — treating as nothing", spec.eventType());
                continue;
            }
            buildScene(spec, inst, party.isEmpty() ? null : party.get(0));
            EncounterContextImpl ctx = new EncounterContextImpl(spec, inst, level, graph, spawn, config, now, party);
            try {
                behaviour.onTrigger(ctx);
            } catch (Exception ex) {
                LOG.warn("onTrigger failed for spec {}: {}", spec.id(), ex.toString());
                spawn.despawnTracked(level, inst);
                continue;
            }
            inst.setPhase(EncounterPhase.ACTIVE);
            state.instances().add(inst);
            if (config.debugActionbar) {
                party.forEach(p -> p.displayClientMessage(
                        net.minecraft.network.chat.Component.literal("[encounter] " + spec.id()), true));
            }
            LOG.info("Triggered {} ({}) on edge {} for party of {}", spec.id(), spec.eventType(), w.edgeId(), party.size());
        }
        for (String id : consumed) state.windows().remove(id);
        if (!consumed.isEmpty()) state.setDirty();
    }

    private void tickActive(long now) {
        Iterator<EncounterInstance> it = state.instances().iterator();
        boolean dirty = false;
        while (it.hasNext()) {
            EncounterInstance inst = it.next();
            EncounterSpec spec = findSpec(inst.specId());
            ArchetypeBehaviour behaviour = behaviours.forKind(inst.kind());
            if (spec == null || behaviour == null) {
                spawn.despawnTracked(level, inst);
                it.remove();
                dirty = true;
                continue;
            }
            List<ServerPlayer> party = partyNear(inst.triggerPos());
            EncounterContextImpl ctx = new EncounterContextImpl(spec, inst, level, graph, spawn, config, now, party);
            TickResult result;
            try {
                result = behaviour.onTick(ctx);
            } catch (Exception ex) {
                LOG.warn("onTick failed for {}: {}", inst.specId(), ex.toString());
                result = TickResult.EXPIRED;
            }
            if (result == TickResult.CONTINUE) continue;
            inst.setPhase(result == TickResult.RESOLVED ? EncounterPhase.RESOLVED : EncounterPhase.EXPIRED);
            try {
                behaviour.onCleanup(ctx);
            } catch (Exception ex) {
                LOG.warn("onCleanup failed for {}: {}", inst.specId(), ex.toString());
                spawn.despawnTracked(level, inst);
            }
            inst.setPhase(EncounterPhase.CLEANED);
            it.remove();
            dirty = true;
            LOG.info("Encounter {} on edge {} -> {}", inst.specId(), inst.edgeId(), result);
        }
        if (dirty) state.setDirty();
    }

    // -------- helpers --------

    private Optional<EncounterSpec> pickEligibleSpec(EncounterState.Window w) {
        ResourceLocation biome = graph.biomeAt(level, w.edgeId(), w.triggerDist()).orElse(null);
        List<EncounterSpec> pool = new ArrayList<>();
        long total = 0;
        for (EncounterSpec s : specs.all()) {
            EncounterCategory c = s.category();
            if (s.armedOnly()) continue; // fired only when armed for a player (or by /ce fire)
            if (!config.categoryEnabled(c)) continue;
            if (!biomeOk(s, biome)) continue;
            long wgt = (long) Math.max(0, s.weight()) * Math.max(0, config.categoryWeight(c));
            if (wgt <= 0) continue;
            pool.add(s);
            total += wgt;
        }
        if (pool.isEmpty() || total <= 0) return Optional.empty();
        long roll = (long) (rng.nextDouble() * total);
        for (EncounterSpec s : pool) {
            roll -= (long) Math.max(0, s.weight()) * Math.max(0, config.categoryWeight(s.category()));
            if (roll < 0) return Optional.of(s);
        }
        return Optional.of(pool.get(pool.size() - 1));
    }

    private static boolean biomeOk(EncounterSpec s, ResourceLocation biome) {
        String b = biome == null ? null : biome.toString();
        if (!s.biomeWhitelist().isEmpty()) {
            if (b == null || !s.biomeWhitelist().contains(b)) return false;
        }
        if (b != null && s.biomeBlacklist().contains(b)) return false;
        return true;
    }

    private void setCooldowns(EdgeInfo e, List<ServerPlayer> party, long now) {
        state.edgeCooldown().put(e.id(), now + config.perEdgeCooldownTicks);
        state.nodeCooldown().put(e.nodeAId(), now + config.perNodeCooldownTicks);
        state.nodeCooldown().put(e.nodeBId(), now + config.perNodeCooldownTicks);
        for (ServerPlayer p : party) state.playerCooldown().put(p.getUUID(), now + config.perPlayerCooldownTicks);
        state.setDirty();
    }

    private List<ServerPlayer> partyNear(BlockPos pos) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(pos) <= (double) config.partyRadius * config.partyRadius) out.add(p);
        }
        return out;
    }

    private EncounterSpec findSpec(String id) {
        for (EncounterSpec s : specs.all()) if (s.id().equals(id)) return s;
        return null;
    }

    private boolean hasActiveOnEdge(String edgeId) {
        for (EncounterInstance i : state.instances()) if (i.edgeId().equals(edgeId)) return true;
        return false;
    }

    private static boolean cooldownActive(java.util.Map<?, Long> map, Object key, long now) {
        Long until = map.get(key);
        return until != null && until > now;
    }

    /**
     * Force an encounter on an edge using the given player (plus any nearby) as the party. Bypasses
     * the proximity/cooldown gates — for testing/commands only. Returns the spec id fired, or empty.
     */
    public Optional<String> forceTrigger(String edgeId, ServerPlayer player) {
        return fireInternal(edgeId, player, null);
    }

    /** Force a specific spec by id (testing/commands). */
    public Optional<String> forceTriggerSpec(String edgeId, String specId) {
        return fireInternal(edgeId, null, specId);
    }

    private Optional<String> fireInternal(String edgeId, ServerPlayer player, String specId) {
        long now = level.getGameTime();
        if (!state.windows().containsKey(edgeId)) armWindowForce(edgeId);
        EncounterState.Window w = state.windows().get(edgeId);
        if (w == null) return Optional.empty();
        Optional<EdgeInfo> eo = graph.edge(edgeId);
        if (eo.isEmpty()) return Optional.empty();
        EdgeInfo e = eo.get();

        List<ServerPlayer> party = partyNear(w.triggerPos());
        if (player != null && !party.contains(player)) party.add(player);

        Optional<EncounterSpec> specOpt = specId != null
                ? Optional.ofNullable(findSpec(specId))
                : pickEligibleSpec(w);
        if (specOpt.isEmpty()) return Optional.empty();
        EncounterSpec spec = specOpt.get();
        setCooldowns(e, party, now);
        state.windows().remove(edgeId);
        if (spec.eventType() == EventKind.NONE) return Optional.of(spec.id() + " (nothing)");

        EncounterInstance inst = new EncounterInstance(UUID.randomUUID(), spec.id(), spec.eventType(),
                edgeId, w.triggerDist(), w.triggerDist(), w.triggerDist(), w.triggerPos(), now);
        inst.setTriggeredTick(now);
        inst.setPartySizeAtTrigger(party.size());
        inst.setPhase(EncounterPhase.TRIGGERED);
        ArchetypeBehaviour behaviour = behaviours.forKind(spec.eventType());
        if (behaviour == null) return Optional.of(spec.id() + " (no behaviour)");
        buildScene(spec, inst, player != null ? player : (party.isEmpty() ? null : party.get(0)));
        EncounterContextImpl ctx = new EncounterContextImpl(spec, inst, level, graph, spawn, config, now, party);
        try {
            behaviour.onTrigger(ctx);
        } catch (Exception ex) {
            LOG.warn("forceTrigger onTrigger failed: {}", ex.toString());
            spawn.despawnTracked(level, inst);
            return Optional.empty();
        }
        inst.setPhase(EncounterPhase.ACTIVE);
        state.instances().add(inst);
        state.setDirty();
        return Optional.of(spec.id());
    }

    // -------- armed for one player (first-contract encounters) --------

    /** Outcome of an arm call: {@code ok} plus a one-line reason for logs and command feedback. */
    public record ArmResult(boolean ok, String message, BlockPos pos) {
        static ArmResult fail(String why) { return new ArmResult(false, why, null); }
    }

    /**
     * Arm {@code specId} for {@code player} on {@code edgeId} at {@code fraction} (0..1) of its arc length. It fires
     * when the player comes within {@code triggerRadius} of that point, regardless of ambient cooldowns, the category
     * roll and {@code armedOnly}. Re-arming the same spec for the same player replaces the old arm.
     */
    public ArmResult armForPlayer(ServerPlayer player, String specId, String edgeId, double fraction, String family) {
        if (findSpec(specId) == null) return ArmResult.fail("unknown spec " + specId);
        Optional<EdgeInfo> eo = graph.edge(edgeId);
        if (eo.isEmpty()) return ArmResult.fail("unknown edge " + edgeId);
        double f = Math.max(0.0, Math.min(1.0, fraction));
        double dist = eo.get().lengthBlocks() * f;
        Optional<BlockPos> pt = graph.pointAt(edgeId, dist);
        if (pt.isEmpty()) return ArmResult.fail("edge " + edgeId + " has no point at " + (int) dist);
        return addArm(player, specId, edgeId, dist, pt.get(), family);
    }

    /** Arm {@code specId} for {@code player} at a world position (for routes that are not graph edges). */
    public ArmResult armForPlayerAt(ServerPlayer player, String specId, BlockPos pos, String family) {
        if (findSpec(specId) == null) return ArmResult.fail("unknown spec " + specId);
        return addArm(player, specId, "", 0.0, pos, family);
    }

    private ArmResult addArm(ServerPlayer player, String specId, String edgeId, double dist, BlockPos pos, String family) {
        long now = level.getGameTime();
        UUID id = player.getUUID();
        state.playerArms().removeIf(a -> a.player().equals(id) && a.specId().equals(specId));
        state.playerArms().add(new EncounterState.PlayerArm(id, specId, edgeId, dist, pos,
                family == null ? "" : family, now, now + config.armedExpiryTicks));
        state.setDirty();
        LOG.info("Armed {} for {} at {} (edge={}, family={}, expires in {} ticks)", specId,
                player.getGameProfile().getName(), pos.toShortString(), edgeId.isEmpty() ? "-" : edgeId,
                family == null || family.isEmpty() ? "detect" : family, config.armedExpiryTicks);
        return new ArmResult(true, "armed " + specId + " at " + pos.toShortString(), pos);
    }

    /** Remove every arm for {@code player} (a cancelled or completed contract). Returns how many were removed. */
    public int disarm(UUID player) {
        int before = state.playerArms().size();
        state.playerArms().removeIf(a -> a.player().equals(player));
        int n = before - state.playerArms().size();
        if (n > 0) state.setDirty();
        return n;
    }

    public List<EncounterState.PlayerArm> playerArms() { return List.copyOf(state.playerArms()); }

    /** Remove one arm (it is about to be fired by hand). */
    public void disarmOne(EncounterState.PlayerArm a) {
        if (state.playerArms().remove(a)) state.setDirty();
    }

    private void checkPlayerArms(long now) {
        if (state.playerArms().isEmpty()) return;
        Iterator<EncounterState.PlayerArm> it = state.playerArms().iterator();
        List<EncounterState.PlayerArm> due = new ArrayList<>();
        boolean dirty = false;
        while (it.hasNext()) {
            EncounterState.PlayerArm a = it.next();
            if (now > a.expiresTick()) {
                it.remove();
                dirty = true;
                LOG.info("Arm {} for {} lapsed unfired", a.specId(), a.player());
                continue;
            }
            ServerPlayer p = playerInLevel(a.player());
            if (p == null || !p.isAlive()) continue;
            if (p.blockPosition().distSqr(a.pos()) > (double) config.triggerRadius * config.triggerRadius) continue;
            it.remove();
            dirty = true;
            due.add(a);
        }
        if (dirty) state.setDirty();
        for (EncounterState.PlayerArm a : due) {
            fireArmed(a, playerInLevel(a.player()), now);
        }
    }

    /** Fire an armed spec now (also used by {@code /ce armed fire}). Returns a one-line outcome. */
    public String fireArmed(EncounterState.PlayerArm a, ServerPlayer player, long now) {
        EncounterSpec spec = findSpec(a.specId());
        if (spec == null) return "spec " + a.specId() + " no longer loaded";
        String name = player == null ? a.player().toString() : player.getGameProfile().getName();

        // L5: a raider of the player's ship family, when that family has one, replaces the spec's own body.
        if (!spec.familyRaiders().isEmpty()) {
            String family = a.family() == null || a.family().isEmpty() ? ScenePlacer.detectFamily(player) : a.family();
            String vehicleNs = ScenePlacer.detectFamily(player);
            for (ScenePart.FamilyRaider r : spec.familyRaiders()) {
                boolean match = (!r.family().isEmpty() && r.family().equalsIgnoreCase(family))
                        || (!r.vehicleNamespace().isEmpty() && r.vehicleNamespace().equalsIgnoreCase(vehicleNs));
                if (!match) continue;
                if (!r.requiresMod().isEmpty() && !modLoaded(r.requiresMod())) {
                    LOG.info("{}: family '{}' raider needs mod {} (absent); using the spec's own scene", spec.id(), r.family(), r.requiresMod());
                    break;
                }
                int ran = ScenePlacer.runCommands(level, r.commands(), a.pos(), player, spec.id());
                if (ran > 0) {
                    LOG.info("Fired armed {} for {}: delegated to the {} family raider ({} command(s))", spec.id(), name, r.family(), ran);
                    return "delegated to " + r.family() + " raider";
                }
                LOG.info("{}: {} raider commands did not run; using the spec's own scene", spec.id(), r.family());
                break;
            }
        }

        String edgeId = a.edgeId() == null || a.edgeId().isEmpty() ? "armed:" + a.player() : a.edgeId();
        List<ServerPlayer> party = partyNear(a.pos());
        if (player != null && !party.contains(player)) party.add(player);
        EncounterInstance inst = new EncounterInstance(UUID.randomUUID(), spec.id(), spec.eventType(),
                edgeId, a.dist(), a.dist(), a.dist(), a.pos(), now);
        inst.setTriggeredTick(now);
        inst.setPartySizeAtTrigger(party.size());
        inst.setPhase(EncounterPhase.TRIGGERED);
        if (player != null) state.playerCooldown().put(player.getUUID(), now + config.perPlayerCooldownTicks);
        buildScene(spec, inst, player);
        ArchetypeBehaviour behaviour = behaviours.forKind(spec.eventType());
        if (behaviour == null) {
            LOG.info("Fired armed {} for {} (scene only, kind {})", spec.id(), name, spec.eventType());
            state.setDirty();
            return "scene only";
        }
        EncounterContextImpl ctx = new EncounterContextImpl(spec, inst, level, graph, spawn, config, now, party);
        try {
            behaviour.onTrigger(ctx);
        } catch (Exception ex) {
            LOG.warn("armed onTrigger failed for {}: {}", spec.id(), ex.toString());
            spawn.despawnTracked(level, inst);
            return "failed: " + ex;
        }
        inst.setPhase(EncounterPhase.ACTIVE);
        state.instances().add(inst);
        state.setDirty();
        LOG.info("Fired armed {} ({}) for {} at {}: {} entit(ies)", spec.id(), spec.eventType(), name,
                inst.triggerPos().toShortString(), inst.spawnedEntities().size());
        return "fired " + spec.id() + " with " + inst.spawnedEntities().size() + " entities";
    }

    /**
     * Scene specs: move the scene a few blocks off the road (the verge) or keep it on the water, place the template,
     * crate and commands, and make the scene the instance's centre so the groups spawn around it.
     */
    private void buildScene(EncounterSpec spec, EncounterInstance inst, ServerPlayer player) {
        if (!spec.hasScene()) return;
        BlockPos base = inst.triggerPos();
        double ang = rng.nextDouble() * Math.PI * 2;
        BlockPos verge = base.offset((int) Math.round(Math.cos(ang) * config.spawnOffset), 0,
                (int) Math.round(Math.sin(ang) * config.spawnOffset));
        BlockPos origin = spawn.findGround(level, verge);
        if (origin == null) origin = spawn.findGround(level, base);
        if (origin == null) {
            LOG.info("{}: scene column not loaded at {}; spawning without the scene", spec.id(), base.toShortString());
            return;
        }
        inst.setTriggerPos(origin);
        ScenePlacer.place(level, spec, inst, origin);
        if (!spec.commands().isEmpty()) ScenePlacer.runCommands(level, spec.commands(), origin, player, spec.id());
    }

    /** The armed player if they are in this engine's level (the overworld); null when offline or elsewhere. */
    private ServerPlayer playerInLevel(UUID id) {
        for (ServerPlayer p : level.players()) if (p.getUUID().equals(id)) return p;
        return null;
    }

    private static boolean modLoaded(String modId) {
        try {
            return net.neoforged.fml.ModList.get().isLoaded(modId);
        } catch (Throwable t) {
            return false;
        }
    }

    // -------- command/status accessors --------

    public int windowCount() { return state.windows().size(); }
    public List<EncounterState.Window> windows() { return List.copyOf(state.windows().values()); }
    public int activeCount() { return state.instances().size(); }
    public List<EncounterInstance> activeInstances() { return state.instances(); }
    public int specCount() { return specs.size(); }

    public long playerCooldownUntil(UUID playerId) {
        return state.playerCooldown().getOrDefault(playerId, 0L);
    }

    public void deferPlayerCooldown(UUID playerId, long untilTick) {
        long cur = state.playerCooldown().getOrDefault(playerId, 0L);
        if (untilTick > cur) {
            state.playerCooldown().put(playerId, untilTick);
            state.setDirty();
        }
    }

    public void clearAll() {
        for (EncounterInstance i : new ArrayList<>(state.instances())) spawn.despawnTracked(level, i);
        state.instances().clear();
        state.windows().clear();
        state.setDirty();
    }
}
