package io.github.connerkward.caravanencounters.api;

import io.github.connerkward.caravanencounters.CaravanEncounters;
import io.github.connerkward.caravanencounters.engine.EncounterEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/**
 * The entry point a contract mod calls to arm an encounter for one player. Every signature uses only vanilla types
 * and strings, so a caller can bind to it with a compileOnly dependency (guarded by
 * {@code ModList.get().isLoaded("tradewind_caravan_encounters")}) or by reflection, or skip Java entirely and run
 * {@code /caravanencounters firstcontract ...} (see {@code EncounterCommands}). Server thread only.
 *
 * <p>All methods return {@code false} (never throw) when the engine is inert (no caravan-roads graph and no mock
 * provider), the spec is unknown, or the edge is unknown.
 */
public final class CaravanEncountersApi {

    /** Where along the edge the first-contract encounter sits (MVP-LOOP 2.6: "at ~40% of its edge"). */
    public static final double FIRST_CONTRACT_FRACTION = 0.4;

    private CaravanEncountersApi() {}

    /** True when the engine is running this session (a graph source exists). */
    public static boolean isActive() {
        return CaravanEncounters.engine() != null;
    }

    /**
     * Arm the first-contract encounter (MVP L14 land / L5 sea) for {@code player} on {@code edgeId}, at 40% of the
     * edge. {@code edgeKind} is {@code "ROAD"} or {@code "WATER"} (caravan-roads {@code EdgeKind} names; anything
     * not WATER counts as land). {@code shipFamily} is the hull family the player sails (e.g. {@code "smallships"},
     * {@code "sable"}) or null to detect it from the ridden entity when the encounter fires.
     */
    public static boolean armFirstContract(ServerPlayer player, String edgeKind, String edgeId, String shipFamily) {
        return arm(player, firstContractSpec(edgeKind), edgeId, FIRST_CONTRACT_FRACTION, shipFamily);
    }

    /** As {@link #armFirstContract}, at a world position instead of an edge (a route that is not a graph edge). */
    public static boolean armFirstContractAt(ServerPlayer player, String edgeKind, BlockPos pos, String shipFamily) {
        return armAt(player, firstContractSpec(edgeKind), pos, shipFamily);
    }

    /** Arm any loaded spec (id like {@code caravanencounters/first_contract_land}) at {@code fraction} of an edge. */
    public static boolean arm(ServerPlayer player, String specId, String edgeId, double fraction, String shipFamily) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null || player == null) return false;
        return e.armForPlayer(player, specId, edgeId, fraction, shipFamily).ok();
    }

    /** Arm any loaded spec at a world position. */
    public static boolean armAt(ServerPlayer player, String specId, BlockPos pos, String shipFamily) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null || player == null || pos == null) return false;
        return e.armForPlayerAt(player, specId, pos, shipFamily).ok();
    }

    /** Drop every armed encounter for {@code player} (contract cancelled, delivered or expired). */
    public static int disarm(ServerPlayer player) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null || player == null) return 0;
        return e.disarm(player.getUUID());
    }

    /** The configured first-contract spec id for an edge kind. */
    public static String firstContractSpec(String edgeKind) {
        boolean sea = edgeKind != null && edgeKind.trim().toUpperCase(Locale.ROOT).equals("WATER");
        return sea ? CaravanEncounters.config().firstContractSeaSpec : CaravanEncounters.config().firstContractLandSpec;
    }
}
