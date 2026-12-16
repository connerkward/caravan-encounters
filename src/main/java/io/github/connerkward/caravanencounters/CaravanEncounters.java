package io.github.connerkward.caravanencounters;

import io.github.connerkward.caravanencounters.archetype.BehaviourRegistry;
import io.github.connerkward.caravanencounters.archetype.SpawnHelperImpl;
import io.github.connerkward.caravanencounters.command.EncounterCommands;
import io.github.connerkward.caravanencounters.config.EncountersConfig;
import io.github.connerkward.caravanencounters.engine.EncounterEngine;
import io.github.connerkward.caravanencounters.caravanroads.CaravanRoadsIntegration;
import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.graph.MockGraphProvider;
import io.github.connerkward.caravanencounters.graph.PathReadyListener;
import io.github.connerkward.caravanencounters.loader.EncounterLoader;
import io.github.connerkward.caravanencounters.persistence.EncounterState;
import io.github.connerkward.caravanencounters.spec.SpecRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Caravan Encounters — server-side NeoForge 1.21.1 mod. Arms encounters along
 * captured road edges via the Country Roads Caravan Fork graph API (or a mock provider for testing),
 * and loads inert when the fork is absent.
 */
@Mod(CaravanEncounters.MOD_ID)
public final class CaravanEncounters {

    public static final String MOD_ID = "tradewind_caravan_encounters";
    private static final Logger LOG = LoggerFactory.getLogger("tradewind_caravan_encounters");

    private static EncountersConfig config;
    private static final SpecRegistry REGISTRY = new SpecRegistry();
    private static final BehaviourRegistry BEHAVIOURS = new BehaviourRegistry();

    private static EncounterEngine engine;
    private static MockGraphProvider mock;
    private static GraphSource graphSource;
    // One shared loader instance: it caches datapack + compat specs and republishes their union, so
    // loadCompatFile must be called on the SAME instance that handles the resource reload.
    private static EncounterLoader loader;

    public CaravanEncounters() {
        Path cfgFile = FMLPaths.CONFIGDIR.get().resolve("tradewind_caravan_encounters.json");
        config = EncountersConfig.load(cfgFile);
        loader = new EncounterLoader(REGISTRY, config);
        NeoForge.EVENT_BUS.register(this);
        LOG.info("Caravan Encounters loaded (mockProvider={})", config.mockProvider);
    }

    public static EncountersConfig config() { return config; }
    public static SpecRegistry registry() { return REGISTRY; }
    public static EncounterEngine engine() { return engine; }
    public static MockGraphProvider mock() { return mock; }
    public static GraphSource graphSource() { return graphSource; }

    @SubscribeEvent
    public void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(loader);
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();

        EncounterState state = level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(EncounterState::new, EncounterState::load, null), EncounterState.NAME);

        AtomicReference<EncounterEngine> engineRef = new AtomicReference<>();
        PathReadyListener listener = (edgeId, backfilled) -> {
            EncounterEngine en = engineRef.get();
            if (en != null) en.onPathReady(edgeId, backfilled);
        };

        if (config.mockProvider) {
            mock = new MockGraphProvider();
            mock.setPathReadyListener(listener);
            graphSource = mock;
            LOG.info("Using MOCK graph provider (debug).");
        } else {
            graphSource = CaravanRoadsIntegration.tryCreate(server, listener);
            if (graphSource == null) {
                LOG.info("Caravan Encounters is INERT this run (no graph source). Set mockProvider=true to test.");
                return;
            }
        }

        SpawnHelperImpl spawn = new SpawnHelperImpl(config, graphSource, level.getRandom());
        engine = new EncounterEngine(level, graphSource, REGISTRY, config, BEHAVIOURS, spawn, state);
        engineRef.set(engine);

        // merge an extra single-list spec file, if the player dropped one in config/
        Path compat = FMLPaths.CONFIGDIR.get().resolve("caravanencounters_extra.json");
        try {
            loader.loadCompatFile(compat);
        } catch (Exception ex) {
            LOG.warn("compat file load skipped: {}", ex.toString());
        }

        LOG.info("Engine ready: {} specs, graph source={}.", REGISTRY.size(), graphSource.isReal() ? "caravan-roads" : "mock");
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (engine != null) {
            engine.tick();
        }
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        EncounterCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        engine = null;
        mock = null;
        graphSource = null;
    }
}
