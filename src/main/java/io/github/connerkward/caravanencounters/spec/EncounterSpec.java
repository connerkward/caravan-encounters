package io.github.connerkward.caravanencounters.spec;

import java.util.List;

/**
 * One loaded encounter spec, using the spec schema plus a stable
 * {@code id} (the per-spec file name, or a synthesised id for compat-file entries) and a {@code source}
 * tag for diagnostics.
 *
 * <p>JSON shape (loaded unchanged):
 * {@code {"eventType": "AMBUSH", "weight": 4, "groups": [ ... ], "biomeWhitelist": [], "biomeBlacklist": []}}.
 * Unsupported fields are tolerated and logged by the loader, never a load failure.
 *
 * <p>Port additions (all optional, absent on every default spec): {@code armedOnly} (never rolled on a road
 * window, only fired when armed for a player or by {@code /ce fire}), {@code place} (a block template placed at
 * the scene), {@code crate} (one container with a loot table), {@code commands} (server commands run at the
 * scene) and {@code familyRaiders} (hand the encounter to a raider of the player's ship family when one
 * exists). See {@code docs/README.md} "Spec format".
 */
public record EncounterSpec(
        String id,
        EventKind eventType,
        int weight,
        List<Group> groups,
        List<String> biomeWhitelist,
        List<String> biomeBlacklist,
        String source,
        boolean armedOnly,
        List<ScenePart.Block> place,
        ScenePart.Crate crate,
        List<String> commands,
        List<ScenePart.FamilyRaider> familyRaiders) {

    public EncounterSpec {
        if (groups == null) groups = List.of();
        if (biomeWhitelist == null) biomeWhitelist = List.of();
        if (biomeBlacklist == null) biomeBlacklist = List.of();
        if (place == null) place = List.of();
        if (commands == null) commands = List.of();
        if (familyRaiders == null) familyRaiders = List.of();
        if (weight < 0) weight = 0;
    }

    /** A base-schema spec (no port additions). */
    public EncounterSpec(String id, EventKind eventType, int weight, List<Group> groups,
                         List<String> biomeWhitelist, List<String> biomeBlacklist, String source) {
        this(id, eventType, weight, groups, biomeWhitelist, biomeBlacklist, source,
                false, List.of(), null, List.of(), List.of());
    }

    public EncounterCategory category() {
        return EncounterCategory.from(eventType);
    }

    /** True when the spec places blocks, a crate or runs commands at a scene point. */
    public boolean hasScene() {
        return !place.isEmpty() || crate != null || !commands.isEmpty();
    }
}
