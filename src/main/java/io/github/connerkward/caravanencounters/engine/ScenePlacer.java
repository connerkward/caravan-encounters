package io.github.connerkward.caravanencounters.engine;

import io.github.connerkward.caravanencounters.spec.EncounterSpec;
import io.github.connerkward.caravanencounters.spec.ScenePart;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;

/**
 * Builds a spec's scene: its {@code place} block template, its salvage {@code crate} and its {@code commands}.
 * Blocks only go where the world has air, water or another replaceable block, and only in loaded chunks; nothing
 * here loads a chunk. Placed blocks are left in the world when the encounter ends (the wreck or wagon stays as
 * scenery; persistent wrecks are ruled in, MVP L18).
 */
public final class ScenePlacer {

    private static final Logger LOG = LoggerFactory.getLogger("caravanencounters/scene");

    private ScenePlacer() {}

    /** Place the template and crate at {@code origin}; returns the crate position, or null when none was placed. */
    public static BlockPos place(ServerLevel level, EncounterSpec spec, EncounterInstance inst, BlockPos origin) {
        int placed = 0, skipped = 0;
        for (ScenePart.Block b : spec.place()) {
            BlockPos p = origin.offset(b.dx(), b.dy(), b.dz());
            BlockState st = parse(level, b.block(), spec.id());
            if (st == null) { skipped++; continue; }
            if (setIfFree(level, p, st)) placed++; else skipped++;
        }
        BlockPos cratePos = null;
        ScenePart.Crate c = spec.crate();
        if (c != null) {
            BlockPos p = origin.offset(c.dx(), c.dy(), c.dz());
            BlockState st = parse(level, c.block(), spec.id());
            if (st != null && setIfFree(level, p, st)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be != null) {
                    CompoundTag tag = new CompoundTag();
                    if (c.name() != null) tag.putString("CustomName", Component.Serializer.toJson(Component.literal(c.name()), level.registryAccess()));
                    if (c.lootTable() != null) {
                        tag.putString("LootTable", c.lootTable());
                        tag.putLong("LootTableSeed", level.getRandom().nextLong());
                    }
                    try {
                        be.loadWithComponents(tag, level.registryAccess());
                        be.setChanged();
                    } catch (Exception ex) {
                        LOG.warn("crate for {}: could not set name/loot ({})", spec.id(), ex.toString());
                    }
                }
                cratePos = p;
                inst.behaviourData().put("cratePos", NbtUtils.writeBlockPos(p));
            } else {
                LOG.warn("crate for {}: no free spot at {}", spec.id(), p.toShortString());
            }
        }
        LOG.info("Scene for {} at {}: {} block(s) placed, {} skipped, crate={}", spec.id(), origin.toShortString(),
                placed, skipped, cratePos == null ? "none" : cratePos.toShortString());
        return cratePos;
    }

    /**
     * Run command lines as the server (permission 4), positioned at {@code origin} in {@code level}. Placeholders:
     * {@code {x} {y} {z}} (origin), {@code {dim}} (dimension id), {@code {player}} (the armed player's name, or the
     * nearest party member). Returns how many commands reported success; a command whose mod is absent fails
     * to parse and is logged, never fatal.
     */
    public static int runCommands(ServerLevel level, List<String> commands, BlockPos origin, ServerPlayer player, String specId) {
        MinecraftServer server = level.getServer();
        CommandSourceStack src = server.createCommandSourceStack()
                .withLevel(level)
                .withPosition(Vec3.atBottomCenterOf(origin))
                .withSuppressedOutput();
        int ok = 0;
        for (String raw : commands) {
            String cmd = raw.replace("{x}", Integer.toString(origin.getX()))
                    .replace("{y}", Integer.toString(origin.getY()))
                    .replace("{z}", Integer.toString(origin.getZ()))
                    .replace("{dim}", level.dimension().location().toString())
                    .replace("{player}", player == null ? "@p" : player.getGameProfile().getName());
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            var parsed = server.getCommands().getDispatcher().parse(cmd, src);
            if (parsed.getReader().canRead() || !parsed.getExceptions().isEmpty()) {
                LOG.info("{}: command not available here, skipped: {}", specId, cmd);
                continue;
            }
            try {
                java.util.concurrent.atomic.AtomicBoolean success = new java.util.concurrent.atomic.AtomicBoolean(false);
                var tracked = server.getCommands().getDispatcher().parse(cmd,
                        src.withCallback((succeeded, result) -> { if (succeeded) success.set(true); }));
                server.getCommands().performCommand(tracked, cmd);
                if (success.get()) {
                    ok++;
                    LOG.info("{}: ran command: {}", specId, cmd);
                } else {
                    LOG.info("{}: command ran but reported failure: {}", specId, cmd);
                }
            } catch (Exception ex) {
                LOG.warn("{}: command failed: {} ({})", specId, cmd, ex.toString());
            }
        }
        return ok;
    }

    /**
     * The ship family the player is sailing: the namespace of the entity they ride (e.g. {@code smallships}), or
     * empty when they ride nothing. Sable/Create hulls are not ridden entities, so a contract that knows the hull
     * passes the family explicitly instead.
     */
    public static String detectFamily(ServerPlayer player) {
        if (player == null) return "";
        var root = player.getRootVehicle();
        if (root == null || root == player) return "";
        return BuiltInRegistries.ENTITY_TYPE.getKey(root.getType()).getNamespace().toLowerCase(Locale.ROOT);
    }

    private static boolean setIfFree(ServerLevel level, BlockPos p, BlockState st) {
        if (!level.hasChunkAt(p)) return false;
        BlockState cur = level.getBlockState(p);
        if (!cur.canBeReplaced()) return false; // air, water, grass, snow layers; never terrain or builds
        if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
            st = st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,
                    cur.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && cur.getFluidState().isSource());
        }
        return level.setBlock(p, st, Block.UPDATE_ALL);
    }

    private static BlockState parse(ServerLevel level, String s, String specId) {
        try {
            return BlockStateParser.parseForBlock(level.holderLookup(net.minecraft.core.registries.Registries.BLOCK), s, false).blockState();
        } catch (Exception ex) {
            LOG.warn("{}: bad block '{}' ({})", specId, s, ex.toString());
            return null;
        }
    }
}
