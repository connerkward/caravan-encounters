package io.github.connerkward.caravanencounters.spec;

import java.util.List;

/** The port's scene additions to the spec schema (see {@link EncounterSpec}). */
public final class ScenePart {

    private ScenePart() {}

    /**
     * One block of a spec's {@code place} template: {@code {"block": "minecraft:spruce_slab[type=top]", "offset": [x, y, z]}}.
     * Offsets are from the scene origin, which is the first free block above the ground (or above the water
     * surface at sea), so {@code y = -1} replaces the top water block. Only air, water and other replaceable
     * blocks are ever overwritten.
     */
    public record Block(String block, int dx, int dy, int dz) {}

    /**
     * The spec's salvage container: {@code {"block": "minecraft:barrel[facing=up]", "offset": [x, y, z],
     * "name": "Salvage Crate", "lootTable": "tradewind_caravan_encounters:chests/salvage_crate"}}.
     */
    public record Crate(String block, int dx, int dy, int dz, String name, String lootTable) {}

    /**
     * A raider of one ship family. When the armed player's family matches ({@code family} passed by the caller, or
     * the namespace of the entity the player rides equals {@code vehicleNamespace}) and {@code requiresMod} is
     * loaded, the encounter runs {@code commands} instead of its own body.
     */
    public record FamilyRaider(String family, String vehicleNamespace, String requiresMod, List<String> commands) {
        public FamilyRaider {
            if (commands == null) commands = List.of();
        }
    }
}
