package io.github.connerkward.caravanencounters.graph;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Synthetic {@link GraphSource} for Phases 1–2 testing (config {@code mockProvider = true}). Edges
 * are straight segments between two points; geometry is linear interpolation. Edges and nodes are
 * added via debug commands, and {@link #firePathReady(String, boolean)} simulates the fork's
 * onPathReady so the engine's arming path is exercised without the real graph.
 */
public final class MockGraphProvider implements GraphSource {

    private final Map<String, Seg> segs = new LinkedHashMap<>();
    private final Map<String, NodeInfo> nodes = new LinkedHashMap<>();
    private PathReadyListener listener;

    private record Seg(EdgeInfo info, BlockPos a, BlockPos b) {}

    @Override
    public boolean isReal() {
        return false;
    }

    /** Add a straight synthetic edge between two world points, plus its two endpoint nodes. */
    public EdgeInfo addEdge(String id, String nodeAId, String typeA, BlockPos a,
                            String nodeBId, String typeB, BlockPos b) {
        double len = Math.sqrt(a.distSqr(b));
        EdgeInfo info = new EdgeInfo(id, nodeAId, nodeBId, len);
        segs.put(id, new Seg(info, a, b));
        nodes.put(nodeAId, new NodeInfo(nodeAId, typeA, a));
        nodes.put(nodeBId, new NodeInfo(nodeBId, typeB, b));
        return info;
    }

    public void firePathReady(String edgeId, boolean backfilled) {
        PathReadyListener l = listener;
        if (l != null && segs.containsKey(edgeId)) {
            l.onPathReady(edgeId, backfilled);
        }
    }

    public void clear() {
        segs.clear();
        nodes.clear();
    }

    @Override
    public Collection<EdgeInfo> edges() {
        List<EdgeInfo> out = new ArrayList<>();
        for (Seg s : segs.values()) out.add(s.info());
        return out;
    }

    @Override
    public Optional<EdgeInfo> edge(String edgeId) {
        Seg s = segs.get(edgeId);
        return s == null ? Optional.empty() : Optional.of(s.info());
    }

    @Override
    public List<NodeInfo> nodes() {
        return new ArrayList<>(nodes.values());
    }

    @Override
    public Optional<BlockPos> pointAt(String edgeId, double distanceAlong) {
        Seg s = segs.get(edgeId);
        if (s == null) return Optional.empty();
        double len = s.info().lengthBlocks();
        double t = len <= 0 ? 0 : Math.max(0, Math.min(1, distanceAlong / len));
        double x = s.a().getX() + (s.b().getX() - s.a().getX()) * t;
        double y = s.a().getY() + (s.b().getY() - s.a().getY()) * t;
        double z = s.a().getZ() + (s.b().getZ() - s.a().getZ()) * t;
        return Optional.of(BlockPos.containing(x, y, z));
    }

    @Override
    public List<BlockPos> subpath(String edgeId, double fromDist, double toDist) {
        List<BlockPos> out = new ArrayList<>();
        Seg s = segs.get(edgeId);
        if (s == null) return out;
        double len = s.info().lengthBlocks();
        double from = Math.max(0, Math.min(len, Math.min(fromDist, toDist)));
        double to = Math.max(0, Math.min(len, Math.max(fromDist, toDist)));
        double step = 4.0;
        for (double d = from; d <= to; d += step) {
            pointAt(edgeId, d).ifPresent(out::add);
        }
        pointAt(edgeId, to).ifPresent(out::add);
        return out;
    }

    @Override
    public Optional<ResourceLocation> biomeAt(ServerLevel level, String edgeId, double distanceAlong) {
        return pointAt(edgeId, distanceAlong).flatMap(pos -> {
            if (!level.hasChunkAt(pos)) return Optional.empty();
            return level.getBiome(pos).unwrapKey().map(k -> k.location());
        });
    }

    @Override
    public void setPathReadyListener(PathReadyListener l) {
        this.listener = l;
    }
}
