package io.github.connerkward.caravanencounters.caravanroads;

import io.github.connerkward.caravanencounters.graph.GraphSource;
import io.github.connerkward.caravanencounters.graph.PathReadyListener;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * The seam's one entry point into the Country Roads Caravan Fork. The mod-main calls
 * {@link #tryCreate} once at server start; everything downstream in the engine only ever sees the
 * {@link GraphSource} interface — it never knows whether the fork is actually present.
 *
 * <h2>Inert-when-absent mechanism</h2>
 * <p>No field or method <b>signature</b> on this class names a fork-API type
 * ({@code CaravanCore}, {@code RoadAddon}, {@code RoadAddons}, ...) — only this mod's own seam
 * ({@link GraphSource}, {@link PathReadyListener}) and vanilla/Forge types ({@link MinecraftServer},
 * {@link ServerLevel}, {@link ModList}). The JVM resolves the types that appear in a class's own
 * field declarations and method signatures as part of verifying/preparing that class, but resolves
 * a type that appears only inside a method's bytecode <i>lazily</i>, the first time that particular
 * bytecode actually executes (JVMS linkage/resolution is deferred to point-of-use, not eager for
 * every constant-pool entry). So:
 * <ul>
 *   <li>Every reference to a fork-API type in this file is fully-qualified <i>inline</i> inside a
 *       method body (never imported), to make the boundary visually obvious: see
 *       {@code CaravanCore.isAvailable()} in {@link #isForkPresent()} and
 *       {@code RoadAddons.registerAddon}/{@code RoadAddon} in {@link CaravanRoadsBridge}.</li>
 *   <li>Every one of those bodies only runs after {@link #isForkPresent()} has already returned
 *       {@code true} — i.e. after {@code countryroads} is confirmed loaded AND
 *       {@code CaravanCore.isAvailable()} already resolved and returned without error.</li>
 *   <li>Both {@link #isForkPresent()} and {@link #tryCreate} additionally wrap their fork-API calls
 *       in {@code try/catch} for {@link LinkageError} (the superclass of
 *       {@code NoClassDefFoundError}/{@code ClassNotFoundException}-at-link-time), so even a
 *       surprise mismatch (e.g. {@code countryroads} loaded but an older/incompatible fork-API jar)
 *       degrades to "absent" instead of throwing.</li>
 *   <li>{@link CaravanRoadsBridge} — which builds the graph source and registers the {@code RoadAddon} — is a
 *       separate class, only loaded by {@link #createReal} after the above checks pass, so it is never loaded
 *       or verified on a server without caravan-roads.</li>
 * </ul>
 * <p>Net effect: loading, verifying, and calling {@link #isForkPresent()} / {@link #tryCreate} on
 * this class never throws {@code NoClassDefFoundError} even when {@code country-roads-fork} is not
 * on the runtime classpath at all — this is exactly the scenario exercised by removing the fork and
 * loading the mod.
 */
public final class CaravanRoadsIntegration {

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/fork");

    private CaravanRoadsIntegration() {}

    /**
     * True iff the {@code countryroads} mod is loaded, its fork-API classes actually resolve, and
     * it has installed a {@code CoreProvider} ({@code CaravanCore.isAvailable()}).
     */
    public static boolean isForkPresent() {
        boolean modLoaded;
        try {
            modLoaded = ModList.get().isLoaded("tradewind_caravan_roads");
        } catch (Throwable t) {
            // ModList not up yet, or this isn't a Forge runtime at all (e.g. a unit test) — treat
            // as absent rather than propagate; this check must never throw.
            modLoaded = false;
        }
        if (!modLoaded) {
            return false;
        }
        try {
            return dev.connerward.caravanroads.api.CaravanCore.isAvailable();
        } catch (LinkageError e) {
            // The countryroads modid is present but its fork-API classes don't actually resolve
            // (stale/mismatched jar) — treat exactly like "fork absent".
            return false;
        }
    }

    /**
     * Creates the real {@link GraphSource} and registers Caravan Encounters' {@code RoadAddon} with
     * the fork, or returns {@code null} (after logging once) if the fork is absent. Never throws —
     * see the class javadoc for how fork-API types are kept out of this class's own signatures so
     * this is safe to call unconditionally at server start regardless of whether the fork is on the
     * classpath.
     *
     * @param server   the running server; the overworld level is resolved from it for the
     *                 {@link CaravanRoadsGraphSource} binding (see {@link CaravanRoadsGraphSource}'s level-binding
     *                 note).
     * @param listener the engine's arming callback, fired on fresh capture and backfill.
     */
    public static GraphSource tryCreate(MinecraftServer server, PathReadyListener listener) {
        if (!isForkPresent()) {
            LOG.info("Country Roads fork not present — Caravan Encounters is inert (no real-graph "
                    + "integration). Enable debug.mockProvider to test.");
            return null;
        }
        try {
            return createReal(server, listener);
        } catch (LinkageError e) {
            LOG.warn("Country Roads fork mod is loaded but its API failed to resolve ({}) — "
                    + "Caravan Encounters is inert.", e.toString());
            return null;
        }
    }

    /**
     * Only reached after {@link #isForkPresent()} returned {@code true}. Everything that names a caravan-roads
     * type, or passes one of our classes where a caravan-roads type is expected, lives in {@link CaravanRoadsBridge}:
     * the JVM verifier checks such an assignment (e.g. {@code registerAddon(new CaravanRoadAddon(...))}) when it
     * verifies the enclosing class, and loading {@code RoadAddon} then fails with {@code NoClassDefFoundError} on a
     * server without caravan-roads. A plain static call with our own types in its signature is resolved lazily, so
     * this class verifies cleanly either way. (Ported as-is from 1.20.1, the code here crashed the 1.21.1 server on
     * startup when caravan-roads was absent; found in the MM-67 load test.)
     */
    private static GraphSource createReal(MinecraftServer server, PathReadyListener listener) {
        return CaravanRoadsBridge.create(server, listener);
    }
}
