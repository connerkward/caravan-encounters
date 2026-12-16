package io.github.connerkward.caravanencounters.archetype;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The spec corpus is the the default data, written for 1.20.1: entity SNBT such as
 * {@code HandItems:[{id:"minecraft:bow",Count:1b,tag:{Enchantments:[...]}}]}, {@code ActiveEffects:[{Id:...}]} and
 * {@code Attributes:[{Name:"generic.attack_damage",...}]}. 1.21.1 reads items as data components and renamed
 * those keys, so the old SNBT would load silently stripped. This runs each spec's SNBT once through Mojang's own
 * entity DataFixer, from the 1.20.1 data version to the running one, and caches the result. New specs may use
 * either shape: SNBT already written for 1.21 passes through the fixer unchanged.
 */
public final class LegacyEntityNbt {

    /** Minecraft 1.20.1's data version: the version the corpus SNBT was written against. */
    public static final int CORPUS_DATA_VERSION = 3465;

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/nbt");
    private static final Map<String, CompoundTag> CACHE = new ConcurrentHashMap<>();

    private LegacyEntityNbt() {}

    /** Parse + upgrade {@code snbt} for an entity of {@code typeId}. Returns a fresh copy; never null. */
    public static CompoundTag upgrade(String snbt, ResourceLocation typeId) {
        String key = typeId + "|" + snbt;
        CompoundTag cached = CACHE.computeIfAbsent(key, k -> compute(snbt, typeId));
        CompoundTag out = cached.copy();
        out.remove("id");
        return out;
    }

    private static CompoundTag compute(String snbt, ResourceLocation typeId) {
        CompoundTag parsed;
        try {
            parsed = TagParser.parseTag(snbt);
        } catch (Exception ex) {
            LOG.warn("Bad SNBT for '{}' ({}) — spawning without it", typeId, ex.toString());
            return new CompoundTag();
        }
        parsed.putString("id", typeId.toString());
        try {
            int now = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
            Dynamic<Tag> fixed = DataFixers.getDataFixer().update(References.ENTITY,
                    new Dynamic<>(NbtOps.INSTANCE, parsed), CORPUS_DATA_VERSION, now);
            if (fixed.getValue() instanceof CompoundTag ct) return ct;
        } catch (Exception ex) {
            LOG.warn("DataFixer could not upgrade SNBT for '{}' ({}) — using it as written", typeId, ex.toString());
        }
        return parsed;
    }
}
