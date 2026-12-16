package io.github.connerkward.caravanencounters.graph;

/**
 * Callback fired by a {@link GraphSource} when an edge's route becomes available (fresh capture or
 * backfill). The engine arms encounters off this, off the road graph's
 * {@code onPathReady}.
 */
@FunctionalInterface
public interface PathReadyListener {
    void onPathReady(String edgeId, boolean backfilled);
}
