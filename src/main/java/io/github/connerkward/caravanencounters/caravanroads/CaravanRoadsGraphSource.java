package io.github.connerkward.caravanencounters.caravanroads;

import io.github.connerkward.caravanencounters.graph.EdgeInfo;
import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.graph.NodeInfo;
import io.github.connerkward.caravanencounters.graph.PathReadyListener;
import dev.connerward.caravanroads.api.BiomeSegment;
import dev.connerward.caravanroads.api.CaravanCore;
import dev.connerward.caravanroads.api.GraphEdge;
import dev.connerward.caravanroads.api.GraphNode;
import dev.connerward.caravanroads.api.PathView;
import dev.connerward.caravanroads.api.RoadGraphView;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Real {@link GraphSource}: reads the Country Roads Caravan Fork Phase 2 API ({@link CaravanCore})
 * for one bound {@link ServerLevel}. Only ever constructed by
 * {@link CaravanRoadsIntegration#tryCreate(net.minecraft.server.MinecraftServer, PathReadyListener)} after
 * it has already confirmed the fork is present ({@code isForkPresent()} true, which itself checks
 * {@link CaravanCore#isAvailable()}) — so this class is free to name fork-API types directly in its
 * own fields and method signatures. By the time the JVM needs to load/verify
 * {@code CaravanRoadsGraphSource.class} (the {@code new CaravanRoadsGraphSource(...)} call site in
 * {@code CaravanRoadsIntegration}), presence is already guaranteed; see {@link CaravanRoadsIntegration} for the
 * inert-when-absent mechanism that keeps this class from ever being touched otherwise.
 *
 * <p><b>Level binding.</b> Caravan Encounters drives one world (the overworld) at a time, so a
 * single instance is constructed once per {@link ServerLevel} and holds it for the server's
 * lifetime — {@link #edges()}, {@link #edge(String)}, {@link #nodes()}, {@link #pointAt}, and
 * {@link #subpath} all read through that bound level. {@link #biomeAt} is the one query the
 * {@link GraphSource} interface itself threads a {@code ServerLevel} through on every call; this
 * implementation honors that per-call parameter (not the bound field), so biome lookups stay
 * correct even if a future caller passes a different level than the one this source was built for.
 *
 * <p><b>Never loads chunks.</b> Every method here is a pure read through {@link RoadGraphView} /
 * {@link PathView} — i.e. the graph and polylines the fork has already captured. Nothing in this
 * class calls {@code ServerLevel.getChunk} or anything else that can force world generation.
 */
public final class CaravanRoadsGraphSource implements GraphSource {

    private final ServerLevel level;
    private volatile PathReadyListener listener;

    /**
     * @param level the {@link ServerLevel} this source reads from — see the level-binding note
     *              above. Callers (just {@link CaravanRoadsIntegration}) resolve this once, typically via
     *              {@code server.overworld()}.
     */
    public CaravanRoadsGraphSource(ServerLevel level) {
        this.level = level;
    }

    @Override
    public boolean isReal() {
        return true;
    }

    @Override
    public Collection<EdgeInfo> edges() {
        RoadGraphView graph = CaravanCore.graph(level);
        if (graph == null) {
            return List.of();
        }
        List<EdgeInfo> out = new ArrayList<>();
        for (GraphEdge e : graph.edges()) {
            out.add(toEdgeInfo(e));
        }
        return out;
    }

    @Override
    public Optional<EdgeInfo> edge(String edgeId) {
        RoadGraphView graph = CaravanCore.graph(level);
        if (graph == null) {
            return Optional.empty();
        }
        // RoadGraphView has no direct edge-by-id accessor (only nodes() has node(id)); edges() is
        // the only enumeration, so this is an O(E) scan. Fine at Caravan Encounters' call rates
        // (trigger checks every triggerCheckIntervalTicks, not per-tick-per-entity).
        for (GraphEdge e : graph.edges()) {
            if (e.id().equals(edgeId)) {
                return Optional.of(toEdgeInfo(e));
            }
        }
        return Optional.empty();
    }

    @Override
    public List<NodeInfo> nodes() {
        RoadGraphView graph = CaravanCore.graph(level);
        if (graph == null) {
            return List.of();
        }
        List<NodeInfo> out = new ArrayList<>();
        for (GraphNode n : graph.nodes()) {
            out.add(new NodeInfo(n.id(), n.type(), n.pos()));
        }
        return out;
    }

    @Override
    public Optional<BlockPos> pointAt(String edgeId, double distanceAlong) {
        PathView paths = CaravanCore.paths(level);
        if (paths == null) {
            return Optional.empty();
        }
        return paths.pointAt(edgeId, distanceAlong);
    }

    @Override
    public List<BlockPos> subpath(String edgeId, double fromDist, double toDist) {
        PathView paths = CaravanCore.paths(level);
        if (paths == null) {
            return List.of();
        }
        return paths.subpath(edgeId, fromDist, toDist);
    }

    @Override
    public Optional<ResourceLocation> biomeAt(ServerLevel queryLevel, String edgeId, double distanceAlong) {
        PathView paths = CaravanCore.paths(queryLevel);
        if (paths == null) {
            return Optional.empty();
        }
        List<BiomeSegment> span = paths.biomeSpan(edgeId);
        if (span.isEmpty()) {
            return Optional.empty();
        }
        double clamped = Math.max(0, distanceAlong);
        double consumed = 0;
        for (BiomeSegment seg : span) {
            consumed += seg.lengthBlocks();
            if (clamped <= consumed) {
                return Optional.of(seg.biome());
            }
        }
        // distanceAlong is past the measured span (e.g. a sign-distance / arc-length mismatch, per
        // GraphEdge's "length honesty" contract) — report the last known segment rather than empty.
        return Optional.of(span.get(span.size() - 1).biome());
    }

    @Override
    public void setPathReadyListener(PathReadyListener listener) {
        this.listener = listener;
    }

    /**
     * Invoked by the {@code RoadAddon} that {@link CaravanRoadsIntegration#tryCreate} registers with the
     * fork when it fires {@code onPathReady}. Package-private: only {@link CaravanRoadsIntegration} calls
     * this, routing the fork's callback through this source's own listener wiring rather than
     * calling the engine's {@link PathReadyListener} directly.
     */
    void firePathReady(String edgeId, boolean backfilled) {
        PathReadyListener l = listener;
        if (l != null) {
            l.onPathReady(edgeId, backfilled);
        }
    }

    private static EdgeInfo toEdgeInfo(GraphEdge e) {
        return new EdgeInfo(e.id(), e.nodeA(), e.nodeB(), e.lengthBlocks());
    }
}
