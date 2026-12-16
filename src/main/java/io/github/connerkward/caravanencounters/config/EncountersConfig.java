package io.github.connerkward.caravanencounters.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.connerkward.caravanencounters.spec.EncounterCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Live-changeable balancing config. Defaults combine the base values
 * (strideBlocks 160, triggerRadius 75, spawnOffset 6, maxMarkers 3) with the port's additions
 * (window fractions, party/exclusion radii, concurrency cap, cooldowns, category weights). Loaded
 * from / saved to {@code config/caravanencounters.json}; all fields are plain and tolerantly parsed.
 */
public final class EncountersConfig {

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // --- base scalars ---
    public boolean debugActionbar = false;
    public int maxMarkers = 3;
    public int strideBlocks = 160;
    public int triggerRadius = 75;
    public int spawnOffset = 6;

    // --- debug ---
    /** debug.mockProvider — when true the mock graph provider drives the engine (for Phase 1–2 testing). */
    public boolean mockProvider = false;

    // --- port: window + party ---
    public double windowStartFrac = 0.25;
    public double windowEndFrac = 0.75;
    public int partyRadius = 48;

    // --- port: spawn safety ---
    public int nodeExclusionRadius = 48;

    // --- port: edge eligibility (Phase 3) ---
    public int minEdgeLength = 200;

    // --- port: concurrency + caps ---
    public int maxConcurrentActive = 3;
    public int perEncounterEntityCap = 24;
    public int triggerCheckIntervalTicks = 10;
    public int activeTimeoutTicks = 6000;

    // --- port: cooldowns (ticks) ---
    public long perEdgeCooldownTicks = 24000L;   // default 1 in-game day
    public long perNodeCooldownTicks = 12000L;
    public long perPlayerCooldownTicks = 6000L;

    // --- first-contract encounters (specs armed for one player by a contract) ---
    /** How long an armed-for-player spec waits for its player before it lapses (default 3 in-game days). */
    public long armedExpiryTicks = 72000L;
    public String firstContractLandSpec = "caravanencounters/first_contract_land";
    public String firstContractSeaSpec = "caravanencounters/first_contract_sea";

    // --- port: category enable + weight (ambush 60 / action 10 / peaceful 15 / graveyard 5 / nothing 10) ---
    public boolean enableAmbush = true;
    public boolean enableAction = true;
    public boolean enablePeaceful = true;
    public boolean enableGraveyard = true;
    public boolean enableNothing = true;
    public int weightAmbush = 60;
    public int weightAction = 10;
    public int weightPeaceful = 15;
    public int weightGraveyard = 5;
    public int weightNothing = 10;

    public boolean categoryEnabled(EncounterCategory c) {
        return switch (c) {
            case AMBUSH -> enableAmbush;
            case ACTION -> enableAction;
            case PEACEFUL -> enablePeaceful;
            case GRAVEYARD -> enableGraveyard;
            case NOTHING -> enableNothing;
        };
    }

    public int categoryWeight(EncounterCategory c) {
        return switch (c) {
            case AMBUSH -> weightAmbush;
            case ACTION -> weightAction;
            case PEACEFUL -> weightPeaceful;
            case GRAVEYARD -> weightGraveyard;
            case NOTHING -> weightNothing;
        };
    }

    public static EncountersConfig load(Path file) {
        try {
            if (Files.exists(file)) {
                EncountersConfig cfg = GSON.fromJson(Files.readString(file), EncountersConfig.class);
                if (cfg != null) return cfg;
            }
        } catch (Exception e) {
            LOG.warn("Failed to read {} ({}); using defaults", file, e.toString());
        }
        EncountersConfig cfg = new EncountersConfig();
        cfg.save(file);
        return cfg;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (IOException e) {
            LOG.warn("Failed to write {}: {}", file, e.toString());
        }
    }
}
