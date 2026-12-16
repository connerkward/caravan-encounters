package io.github.connerkward.caravanencounters.loader;

// Sonnet · Claude Code · local

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.connerkward.caravanencounters.config.EncountersConfig;
import io.github.connerkward.caravanencounters.spec.EncounterSpec;
import io.github.connerkward.caravanencounters.spec.EventKind;
import io.github.connerkward.caravanencounters.spec.Group;
import io.github.connerkward.caravanencounters.spec.ScenePart;
import io.github.connerkward.caravanencounters.spec.SpecRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.GsonHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads the encounter spec corpus from two sources and feeds the result to {@link SpecRegistry}:
 *
 * <ol>
 *   <li>Every datapack-provided {@code data/<namespace>/encounters/*.json}, via the vanilla resource
 *       reload cycle ({@link #onResourceManagerReload}).</li>
 *   <li>A single legacy compat file ({@code caravanencounters_extra.json}, our *       autoconfig dump), via {@link #loadCompatFile}, merged alongside the datapack specs.</li>
 * </ol>
 *
 * <p>Implements vanilla's {@link net.minecraft.server.packs.resources.ResourceManagerReloadListener}, registered
 * through NeoForge's {@code AddReloadListenerEvent}.
 *
 * <p>Tolerance contract: a malformed single spec (bad JSON, bad field, unreadable resource) is
 * logged at WARN and skipped — it NEVER aborts the rest of the load. Unsupported/unknown JSON fields
 * on a spec or group are logged at WARN and ignored; the rest of that object still loads normally.
 */
public final class EncounterLoader implements ResourceManagerReloadListener {

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/loader");
    private static final String ENCOUNTERS_PATH = "encounters";

    private static final Set<String> KNOWN_SPEC_FIELDS =
            Set.of("eventType", "weight", "groups", "biomeWhitelist", "biomeBlacklist",
                    // port additions (scene specs, e.g. the first-contract encounters)
                    "armedOnly", "place", "crate", "commands", "familyRaiders", "_comment");
    private static final Set<String> KNOWN_GROUP_FIELDS = Set.of("idOrTag", "countMin", "countMax", "nbt");

    private final SpecRegistry registry;
    private final EncountersConfig config;

    /** Specs most recently loaded from datapacks (replaced wholesale on every reload). */
    private volatile List<EncounterSpec> datapackSpecs = List.of();
    /** Specs most recently loaded from the legacy compat file (persists across datapack reloads). */
    private volatile List<EncounterSpec> compatSpecs = List.of();

    public EncounterLoader(SpecRegistry registry, EncountersConfig config) {
        this.registry = registry;
        this.config = config;
    }

    // ------------------------------------------------------------------
    // Datapack reload
    // ------------------------------------------------------------------

    @Override
    public void onResourceManagerReload(ResourceManager rm) {
        Map<ResourceLocation, Resource> found;
        try {
            found = rm.listResources(ENCOUNTERS_PATH, rl -> rl.getPath().endsWith(".json"));
        } catch (Exception e) {
            LOG.warn("Failed to list data/*/encounters/*.json resources ({}); keeping previous {} datapack spec(s)",
                    e.toString(), datapackSpecs.size());
            return;
        }

        List<EncounterSpec> loaded = new ArrayList<>();
        int warnings = 0;

        for (Map.Entry<ResourceLocation, Resource> entry : found.entrySet()) {
            ResourceLocation location = entry.getKey();
            String id = location.getNamespace() + "/" + stripJsonSuffix(location.getPath());
            String source = location.toString();
            try {
                JsonObject obj = readJsonObject(entry.getValue());
                EncounterSpec spec = parseSpec(obj, id, source);
                if (spec != null) {
                    loaded.add(spec);
                } else {
                    warnings++;
                }
            } catch (Exception e) {
                LOG.warn("Skipping malformed encounter spec {} ({}): {}", source, id, e.toString());
                warnings++;
            }
        }

        datapackSpecs = List.copyOf(loaded);
        publish();

        LOG.info("Loaded {} encounter spec(s) from {} datapack file(s) ({} warning(s))",
                loaded.size(), found.size(), warnings);
    }

    // ------------------------------------------------------------------
    // Legacy compat file
    // ------------------------------------------------------------------

    /**
     * Reads the legacy single-file {@code caravanencounters_extra.json} (if present) and merges
     * its {@code spawns} array into the registry alongside the datapack specs. Tolerant: any failure
     * to read/parse the file, or any individual malformed entry, is logged at WARN and does not
     * prevent the rest of the load (nor touch the already-loaded datapack specs).
     */
    public void loadCompatFile(Path file) {
        if (file == null || !Files.exists(file)) {
            LOG.info("No legacy compat file at {}; skipping", file);
            return;
        }

        JsonObject root;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (parsed == null || !parsed.isJsonObject()) {
                LOG.warn("Legacy compat file {} is not a JSON object; skipping", file);
                return;
            }
            root = parsed.getAsJsonObject();
        } catch (IOException | JsonParseException e) {
            LOG.warn("Failed to read/parse legacy compat file {}: {}", file, e.toString());
            return;
        }

        logCompatScalars(root, file);

        JsonArray spawns = GsonHelper.getAsJsonArray(root, "spawns", new JsonArray());
        List<EncounterSpec> loaded = new ArrayList<>();
        int warnings = 0;

        for (int i = 0; i < spawns.size(); i++) {
            JsonElement el = spawns.get(i);
            String id = "compat/" + i;
            String source = file.toString();
            try {
                if (!el.isJsonObject()) {
                    LOG.warn("Skipping malformed compat spawn entry {} ({}): not a JSON object", source, id);
                    warnings++;
                    continue;
                }
                EncounterSpec spec = parseSpec(el.getAsJsonObject(), id, "compat:" + source);
                if (spec != null) {
                    loaded.add(spec);
                } else {
                    warnings++;
                }
            } catch (Exception e) {
                LOG.warn("Skipping malformed compat spawn entry {} ({}): {}", source, id, e.toString());
                warnings++;
            }
        }

        compatSpecs = List.copyOf(loaded);
        publish();

        LOG.info("Loaded {} encounter spec(s) from legacy compat file {} ({} warning(s))",
                loaded.size(), file, warnings);
    }

    private static void logCompatScalars(JsonObject root, Path file) {
        try {
            StringBuilder sb = new StringBuilder();
            appendScalar(sb, root, "debugActionbar");
            appendScalar(sb, root, "maxMarkers");
            appendScalar(sb, root, "strideBlocks");
            appendScalar(sb, root, "triggerRadius");
            appendScalar(sb, root, "cooldownSeconds");
            appendScalar(sb, root, "spawnOffset");
            if (sb.length() > 0) {
                LOG.info("Legacy compat file {} scalars: {}", file, sb);
            }
        } catch (Exception e) {
            // Scalars are informational only; never fail the load over them.
            LOG.warn("Failed to read legacy compat file {} scalars: {}", file, e.toString());
        }
    }

    private static void appendScalar(StringBuilder sb, JsonObject root, String field) {
        if (!root.has(field) || root.get(field).isJsonNull()) return;
        if (sb.length() > 0) sb.append(", ");
        sb.append(field).append('=').append(root.get(field));
    }

    // ------------------------------------------------------------------
    // Shared parsing
    // ------------------------------------------------------------------

    /** Merge {@link #datapackSpecs} and {@link #compatSpecs} and push the union to the registry. */
    private void publish() {
        List<EncounterSpec> union = new ArrayList<>(datapackSpecs.size() + compatSpecs.size());
        union.addAll(datapackSpecs);
        union.addAll(compatSpecs);
        registry.setSpecs(union);
    }

    private static JsonObject readJsonObject(Resource resource) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.open(), StandardCharsets.UTF_8))) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (parsed == null || !parsed.isJsonObject()) {
                throw new JsonParseException("expected a JSON object at the top level");
            }
            return parsed.getAsJsonObject();
        }
    }

    /**
     * Parses one spec JSON object. Returns {@code null} (after logging a WARN) only when the object
     * is too malformed to produce any spec at all; otherwise returns a best-effort {@link EncounterSpec}
     * with tolerant defaults for anything missing, warning on unknown fields.
     */
    private static EncounterSpec parseSpec(JsonObject obj, String id, String source) {
        warnUnknownFields(obj, KNOWN_SPEC_FIELDS, source, id, "spec");

        String eventTypeStr = GsonHelper.getAsString(obj, "eventType", null);
        EventKind eventType = EventKind.parse(eventTypeStr);

        int weight = GsonHelper.getAsInt(obj, "weight", 4);

        List<Group> groups = new ArrayList<>();
        JsonArray groupsArr = GsonHelper.getAsJsonArray(obj, "groups", new JsonArray());
        for (JsonElement el : groupsArr) {
            if (!el.isJsonObject()) {
                LOG.warn("{} ({}): skipping non-object group entry", source, id);
                continue;
            }
            Group g = parseGroup(el.getAsJsonObject(), id, source);
            if (g != null) groups.add(g);
        }

        List<String> biomeWhitelist = parseStringList(obj, "biomeWhitelist", id, source);
        List<String> biomeBlacklist = parseStringList(obj, "biomeBlacklist", id, source);

        boolean armedOnly = GsonHelper.getAsBoolean(obj, "armedOnly", false);
        List<ScenePart.Block> place = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(obj, "place", new JsonArray())) {
            if (!el.isJsonObject()) { LOG.warn("{} ({}): skipping non-object place entry", source, id); continue; }
            JsonObject b = el.getAsJsonObject();
            String block = GsonHelper.getAsString(b, "block", "");
            int[] off = offset(b);
            if (block.isBlank()) { LOG.warn("{} ({}): skipping place entry with no block", source, id); continue; }
            place.add(new ScenePart.Block(block, off[0], off[1], off[2]));
        }
        ScenePart.Crate crate = null;
        if (obj.has("crate") && obj.get("crate").isJsonObject()) {
            JsonObject c = obj.getAsJsonObject("crate");
            int[] off = offset(c);
            crate = new ScenePart.Crate(GsonHelper.getAsString(c, "block", "minecraft:barrel[facing=up]"),
                    off[0], off[1], off[2], GsonHelper.getAsString(c, "name", null),
                    GsonHelper.getAsString(c, "lootTable", null));
        }
        List<String> commands = parseStringList(obj, "commands", id, source);
        List<ScenePart.FamilyRaider> raiders = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(obj, "familyRaiders", new JsonArray())) {
            if (!el.isJsonObject()) { LOG.warn("{} ({}): skipping non-object familyRaiders entry", source, id); continue; }
            JsonObject r = el.getAsJsonObject();
            raiders.add(new ScenePart.FamilyRaider(GsonHelper.getAsString(r, "family", ""),
                    GsonHelper.getAsString(r, "vehicleNamespace", ""), GsonHelper.getAsString(r, "requiresMod", ""),
                    parseStringList(r, "commands", id, source)));
        }

        return new EncounterSpec(id, eventType, weight, groups, biomeWhitelist, biomeBlacklist, source,
                armedOnly, place, crate, commands, raiders);
    }

    private static int[] offset(JsonObject o) {
        int[] out = new int[3];
        JsonArray a = GsonHelper.getAsJsonArray(o, "offset", new JsonArray());
        for (int i = 0; i < 3 && i < a.size(); i++) out[i] = a.get(i).getAsInt();
        return out;
    }

    private static Group parseGroup(JsonObject obj, String specId, String source) {
        warnUnknownFields(obj, KNOWN_GROUP_FIELDS, source, specId, "group");

        String idOrTag = GsonHelper.getAsString(obj, "idOrTag", "");
        if (idOrTag.isBlank()) {
            LOG.warn("{} ({}): skipping group with missing/blank idOrTag", source, specId);
            return null;
        }
        int countMin = GsonHelper.getAsInt(obj, "countMin", 1);
        int countMax = GsonHelper.getAsInt(obj, "countMax", 1);

        List<String> nbt = new ArrayList<>();
        JsonArray nbtArr = GsonHelper.getAsJsonArray(obj, "nbt", new JsonArray());
        for (JsonElement el : nbtArr) {
            if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                nbt.add(el.getAsString());
            } else {
                LOG.warn("{} ({}): skipping non-string nbt entry on group '{}'", source, specId, idOrTag);
            }
        }

        return Group.of(idOrTag, countMin, countMax, nbt);
    }

    private static List<String> parseStringList(JsonObject obj, String field, String specId, String source) {
        List<String> out = new ArrayList<>();
        JsonArray arr = GsonHelper.getAsJsonArray(obj, field, new JsonArray());
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                out.add(el.getAsString());
            } else {
                LOG.warn("{} ({}): skipping non-string entry in {}", source, specId, field);
            }
        }
        return out;
    }

    private static void warnUnknownFields(JsonObject obj, Set<String> known, String source, String id, String kind) {
        for (String key : obj.keySet()) {
            if (!known.contains(key)) {
                LOG.warn("{} ({}): unsupported {} field '{}' ignored", source, id, kind, key);
            }
        }
    }

    private static String stripJsonSuffix(String path) {
        String withoutPrefix = path.startsWith(ENCOUNTERS_PATH + "/") ? path.substring(ENCOUNTERS_PATH.length() + 1) : path;
        return withoutPrefix.endsWith(".json") ? withoutPrefix.substring(0, withoutPrefix.length() - 5) : withoutPrefix;
    }
}
