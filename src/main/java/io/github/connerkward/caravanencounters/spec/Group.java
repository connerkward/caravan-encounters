package io.github.connerkward.caravanencounters.spec;

import java.util.List;

/**
 * One spawn group in a spec, matching the spec schema:
 * {@code {"idOrTag": "minecraft:pillager", "countMin": 2, "countMax": 4, "nbt": ["{...}"]}}.
 *
 * <p>{@code idOrTag} is an entity id or a {@code #tag}. {@code nbt} is a list of SNBT strings applied
 * to spawned entities (equipment / effects / attributes / offers, verbatim from the corpus).
 */
public record Group(String idOrTag, int countMin, int countMax, List<String> nbt) {

    public Group {
        if (nbt == null) nbt = List.of();
    }

    public static Group of(String idOrTag, int min, int max) {
        return new Group(idOrTag, min, max, List.of());
    }

    public static Group of(String idOrTag, int min, int max, List<String> nbt) {
        return new Group(idOrTag, min, max, nbt);
    }
}
