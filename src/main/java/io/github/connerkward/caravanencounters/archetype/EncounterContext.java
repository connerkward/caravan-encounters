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

/**
 * Everything a {@link ArchetypeBehaviour} needs for one instance, handed to it by the engine each
 * lifecycle call. The behaviour never reaches outside this context.
 */
public interface EncounterContext {

    EncounterSpec spec();

    EncounterInstance instance();

    ServerLevel level();

    GraphSource graph();

    SpawnHelper spawn();

    EncountersConfig config();

    long gameTick();

    /** Players currently projected onto this edge within the party radius (the engaged party). */
    List<ServerPlayer> party();

    /** The window/trigger world point. */
    BlockPos windowPoint();

    /** Edge geometry convenience (delegates to {@link #graph()} for this instance's edge). */
    Optional<BlockPos> pointAt(double distanceAlong);

    List<BlockPos> subpath(double fromDist, double toDist);
}
