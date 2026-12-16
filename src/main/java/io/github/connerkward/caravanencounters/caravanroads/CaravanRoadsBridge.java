package io.github.connerkward.caravanencounters.caravanroads;

import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.graph.PathReadyListener;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * The only code that hands our objects to caravan-roads. Loaded (and verified) only from
 * {@link CaravanRoadsIntegration#tryCreate} after caravan-roads is confirmed present; see that class.
 */
final class CaravanRoadsBridge {

    private CaravanRoadsBridge() {}

    static GraphSource create(MinecraftServer server, PathReadyListener listener) {
        ServerLevel overworld = server.overworld();
        CaravanRoadsGraphSource source = new CaravanRoadsGraphSource(overworld);
        source.setPathReadyListener(listener);
        dev.connerward.caravanroads.api.RoadAddons.registerAddon(new CaravanRoadAddon(source));
        return source;
    }

    /** Fans caravan-roads' {@code onPathReady} into the engine through {@link CaravanRoadsGraphSource#firePathReady}. */
    private static final class CaravanRoadAddon implements dev.connerward.caravanroads.api.RoadAddon {
        private final CaravanRoadsGraphSource source;

        CaravanRoadAddon(CaravanRoadsGraphSource source) {
            this.source = source;
        }

        @Override
        public String id() {
            return "tradewind_caravan_encounters";
        }

        @Override
        public void onPathReady(ServerLevel level, String edgeId, List<BlockPos> polyline, boolean backfilled) {
            source.firePathReady(edgeId, backfilled);
        }
    }
}
