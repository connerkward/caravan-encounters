package io.github.connerkward.caravanencounters.archetype;

import io.github.connerkward.caravanencounters.config.EncountersConfig;
import io.github.connerkward.caravanencounters.engine.EncounterInstance;
import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.spec.EncounterSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/** Plain {@link EncounterContext} the engine builds for each behaviour call. */
public final class EncounterContextImpl implements EncounterContext {

    private final EncounterSpec spec;
    private final EncounterInstance instance;
    private final ServerLevel level;
    private final GraphSource graph;
    private final SpawnHelper spawn;
    private final EncountersConfig config;
    private final long gameTick;
    private final List<ServerPlayer> party;

    public EncounterContextImpl(EncounterSpec spec, EncounterInstance instance, ServerLevel level,
                                GraphSource graph, SpawnHelper spawn, EncountersConfig config,
                                long gameTick, List<ServerPlayer> party) {
        this.spec = spec;
        this.instance = instance;
        this.level = level;
        this.graph = graph;
        this.spawn = spawn;
        this.config = config;
        this.gameTick = gameTick;
        this.party = party;
    }

    @Override public EncounterSpec spec() { return spec; }
    @Override public EncounterInstance instance() { return instance; }
    @Override public ServerLevel level() { return level; }
    @Override public GraphSource graph() { return graph; }
    @Override public SpawnHelper spawn() { return spawn; }
    @Override public EncountersConfig config() { return config; }
    @Override public long gameTick() { return gameTick; }
    @Override public List<ServerPlayer> party() { return party; }
    @Override public BlockPos windowPoint() { return instance.triggerPos(); }

    @Override
    public Optional<BlockPos> pointAt(double distanceAlong) {
        return graph.pointAt(instance.edgeId(), distanceAlong);
    }

    @Override
    public List<BlockPos> subpath(double fromDist, double toDist) {
        return graph.subpath(instance.edgeId(), fromDist, toDist);
    }
}
