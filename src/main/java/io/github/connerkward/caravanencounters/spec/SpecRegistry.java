package io.github.connerkward.caravanencounters.spec;

import io.github.connerkward.caravanencounters.config.EncountersConfig;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The loaded corpus. The loader (datapack reload + compat reader) calls {@link #setSpecs} after each
 * load; the engine calls {@link #pickWeighted} to choose a spec for a window. Selection combines the
 * port's per-category weight/enable (from config) with the per-spec {@code weight}.
 */
public final class SpecRegistry {

    private final AtomicReference<List<EncounterSpec>> specs = new AtomicReference<>(List.of());

    public void setSpecs(List<EncounterSpec> loaded) {
        specs.set(List.copyOf(loaded));
    }

    public List<EncounterSpec> all() {
        return specs.get();
    }

    public int size() {
        return specs.get().size();
    }

    public List<EncounterSpec> byCategory(EncounterCategory c) {
        List<EncounterSpec> out = new ArrayList<>();
        for (EncounterSpec s : specs.get()) if (s.category() == c) out.add(s);
        return out;
    }

    /**
     * Weighted pick over all enabled specs. Each spec's effective weight is its own {@code weight}
     * scaled by its category weight (so the port's category shaping and the per-spec weights
     * compose). Returns empty when nothing is eligible.
     */
    public Optional<EncounterSpec> pickWeighted(RandomSource rng, EncountersConfig config) {
        List<EncounterSpec> pool = specs.get();
        long total = 0;
        for (EncounterSpec s : pool) {
            total += effectiveWeight(s, config);
        }
        if (total <= 0) return Optional.empty();
        long roll = (long) (rng.nextDouble() * total);
        for (EncounterSpec s : pool) {
            roll -= effectiveWeight(s, config);
            if (roll < 0) return Optional.of(s);
        }
        return Optional.of(pool.get(pool.size() - 1));
    }

    private static long effectiveWeight(EncounterSpec s, EncountersConfig config) {
        EncounterCategory c = s.category();
        if (!config.categoryEnabled(c)) return 0;
        return (long) Math.max(0, s.weight()) * Math.max(0, config.categoryWeight(c));
    }
}
