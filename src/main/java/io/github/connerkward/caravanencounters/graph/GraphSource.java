package io.github.connerkward.caravanencounters.graph;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The engine's abstraction over an edge graph. Two implementations: {@code MockGraphProvider}
 * (synthetic edges, for Phases 1–2 testing) and the add-on adapter {@code CaravanRoadsGraphSource} (reads the
 * Country Roads Caravan Fork Phase 2 API). The engine never references the fork API directly — only
 * this interface — so it runs unchanged on the mock and loads inert when the fork is absent.
 */
public interface GraphSource {

    /** True for the real fork-backed source; false for the mock. */
    boolean isReal();

    Collection<EdgeInfo> edges();

    Optional<EdgeInfo> edge(String edgeId);

    List<NodeInfo> nodes();

    /** The world point at {@code distanceAlong} blocks from the edge start (clamped). */
    Optional<BlockPos> pointAt(String edgeId, double distanceAlong);

    /** Polyline points between two arc-length positions (for patrol waypoints). */
    List<BlockPos> subpath(String edgeId, double fromDist, double toDist);

    /** Biome at an arc-length position, for biome whitelist/blacklist filtering. */
    Optional<ResourceLocation> biomeAt(ServerLevel level, String edgeId, double distanceAlong);

    /** Register the engine's arming callback. The source invokes it on fresh capture and backfill. */
    void setPathReadyListener(PathReadyListener listener);
}
