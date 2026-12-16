package io.github.connerkward.caravanencounters.graph;

/**
 * Minimal edge snapshot the engine needs, decoupled from whether the source is the real fork graph
 * or the mock. Geometry (pointAt/subpath/biome) is resolved through {@link GraphSource}, which owns
 * the polyline.
 */
public record EdgeInfo(String id, String nodeAId, String nodeBId, double lengthBlocks) {}
