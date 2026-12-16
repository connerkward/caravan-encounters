package io.github.connerkward.caravanencounters.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.connerkward.caravanencounters.CaravanEncounters;
import io.github.connerkward.caravanencounters.engine.EncounterEngine;
import io.github.connerkward.caravanencounters.engine.EncounterInstance;
import io.github.connerkward.caravanencounters.graph.MockGraphProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Operator debug commands: {@code /caravanencounters ...} (alias {@code /ce}). Edge ids are quoted strings (real
 * caravan-roads ids look like {@code "cr:-197568495626|cr:55834574829"}); spec ids are the trailing greedy argument.
 */
public final class EncounterCommands {

    private EncounterCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var root = Commands.literal("tradewind_caravan_encounters").requires(s -> s.hasPermission(2))
                .then(Commands.literal("status").executes(EncounterCommands::status))
                .then(Commands.literal("list").executes(EncounterCommands::list))
                .then(Commands.literal("windows").executes(EncounterCommands::windows))
                .then(Commands.literal("clear").executes(EncounterCommands::clear))
                .then(Commands.literal("arm")
                        .then(Commands.argument("edge", StringArgumentType.string()).executes(EncounterCommands::arm)))
                .then(Commands.literal("trigger")
                        .then(Commands.argument("edge", StringArgumentType.string()).executes(EncounterCommands::trigger)))
                .then(Commands.literal("fire")
                        .then(Commands.argument("edge", StringArgumentType.string()).executes(EncounterCommands::fire)
                                .then(Commands.argument("spec", StringArgumentType.greedyString()).executes(EncounterCommands::fireSpec))))
                .then(Commands.literal("mock")
                        .then(Commands.literal("edge")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("a", BlockPosArgument.blockPos())
                                                .then(Commands.argument("b", BlockPosArgument.blockPos())
                                                        .executes(EncounterCommands::mockEdge)))))
                        .then(Commands.literal("pathready")
                                .then(Commands.argument("id", StringArgumentType.word()).executes(EncounterCommands::mockPathReady)))
                        .then(Commands.literal("clear").executes(EncounterCommands::mockClear)));
        root.then(Commands.literal("armfor")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.literal("edge")
                                        .then(Commands.argument("edge", StringArgumentType.string())
                                                .then(Commands.argument("fraction", DoubleArgumentType.doubleArg(0, 1))
                                                        .then(Commands.argument("spec", StringArgumentType.greedyString())
                                                                .executes(c -> armFor(c, true))))))
                                .then(Commands.literal("at")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .then(Commands.argument("spec", StringArgumentType.greedyString())
                                                        .executes(c -> armFor(c, false)))))))
                .then(Commands.literal("firstcontract")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(firstContractKind("land"))
                                .then(firstContractKind("sea"))))
                .then(Commands.literal("arms").executes(EncounterCommands::arms))
                .then(Commands.literal("disarm")
                        .then(Commands.argument("player", EntityArgument.player()).executes(EncounterCommands::disarm)))
                .then(Commands.literal("firearmed")
                        .then(Commands.argument("player", EntityArgument.player()).executes(EncounterCommands::fireArmed)));
        d.register(root);
        d.register(Commands.literal("ce").requires(s -> s.hasPermission(2)).redirect(d.register(root)));
    }

    private static int status(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        var src = ctx.getSource();
        if (e == null) {
            src.sendSuccess(() -> Component.literal("Caravan Encounters: INERT (no graph source). mockProvider="
                    + CaravanEncounters.config().mockProvider), false);
            return 0;
        }
        String provider = CaravanEncounters.graphSource() != null && CaravanEncounters.graphSource().isReal() ? "caravan-roads" : "mock";
        src.sendSuccess(() -> Component.literal(String.format(
                "Caravan Encounters — provider=%s, specs=%d, windows=%d, active=%d/%d",
                provider, e.specCount(), e.windowCount(), e.activeCount(), CaravanEncounters.config().maxConcurrentActive)), false);
        return 1;
    }

    private static int list(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        var src = ctx.getSource();
        if (e == null) { src.sendFailure(Component.literal("inert")); return 0; }
        if (e.activeInstances().isEmpty()) { src.sendSuccess(() -> Component.literal("no active encounters"), false); return 1; }
        for (EncounterInstance i : e.activeInstances()) {
            src.sendSuccess(() -> Component.literal(" - " + i.specId() + " [" + i.kind() + "] edge=" + i.edgeId()
                    + " phase=" + i.phase() + " entities=" + i.spawnedEntities().size()), false);
        }
        return 1;
    }

    private static int windows(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        var src = ctx.getSource();
        if (e == null) { src.sendFailure(Component.literal("inert")); return 0; }
        var ws = e.windows();
        int shown = 0;
        for (var w : ws) {
            if (shown++ >= 20) break;
            src.sendSuccess(() -> Component.literal(" - \"" + w.edgeId() + "\" at " + w.triggerPos().toShortString()
                    + " dist=" + (int) w.triggerDist()), false);
        }
        src.sendSuccess(() -> Component.literal(ws.size() + " armed window(s)"), false);
        return ws.size();
    }

    private static int clear(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        e.clearAll();
        ctx.getSource().sendSuccess(() -> Component.literal("cleared all windows + instances"), false);
        return 1;
    }

    private static int arm(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        String edge = StringArgumentType.getString(ctx, "edge");
        boolean armed = e.armWindowForce(edge);
        ctx.getSource().sendSuccess(() -> Component.literal(armed ? "armed window on " + edge : "could not arm " + edge
                + " (too short / unknown / on cooldown)"), false);
        return armed ? 1 : 0;
    }

    private static int trigger(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        String edge = StringArgumentType.getString(ctx, "edge");
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Optional<String> fired = e.forceTrigger(edge, player);
        ctx.getSource().sendSuccess(() -> Component.literal(fired.map(s -> "triggered: " + s)
                .orElse("no eligible spec / could not trigger " + edge)), false);
        return fired.isPresent() ? 1 : 0;
    }

    /** Console-friendly force-trigger: no player required (party = whoever is near the window, may be empty). */
    private static int fire(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        String edge = StringArgumentType.getString(ctx, "edge");
        Optional<String> fired = e.forceTrigger(edge, null);
        ctx.getSource().sendSuccess(() -> Component.literal(fired.map(s -> "fired: " + s)
                .orElse("no eligible spec / could not fire " + edge)), false);
        return fired.isPresent() ? 1 : 0;
    }

    private static int fireSpec(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        String edge = StringArgumentType.getString(ctx, "edge");
        String spec = StringArgumentType.getString(ctx, "spec");
        Optional<String> fired = e.forceTriggerSpec(edge, spec);
        ctx.getSource().sendSuccess(() -> Component.literal(fired.map(s -> "fired: " + s)
                .orElse("unknown spec '" + spec + "' / could not fire on " + edge)), false);
        return fired.isPresent() ? 1 : 0;
    }

    private static int mockEdge(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        MockGraphProvider mock = CaravanEncounters.mock();
        if (mock == null) { ctx.getSource().sendFailure(Component.literal("mock provider not active (set mockProvider=true)")); return 0; }
        String id = StringArgumentType.getString(ctx, "id");
        BlockPos a = BlockPosArgument.getBlockPos(ctx, "a");
        BlockPos b = BlockPosArgument.getBlockPos(ctx, "b");
        var info = mock.addEdge(id, id + "_a", "VILLAGE", a, id + "_b", "VILLAGE", b);
        mock.firePathReady(id, false);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "mock edge '%s' added, length=%.0f, onPathReady fired", id, info.lengthBlocks())), false);
        return 1;
    }

    private static int mockPathReady(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        MockGraphProvider mock = CaravanEncounters.mock();
        if (mock == null) { ctx.getSource().sendFailure(Component.literal("mock provider not active")); return 0; }
        String id = StringArgumentType.getString(ctx, "id");
        mock.firePathReady(id, false);
        ctx.getSource().sendSuccess(() -> Component.literal("onPathReady fired for " + id), false);
        return 1;
    }

    private static int mockClear(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        MockGraphProvider mock = CaravanEncounters.mock();
        EncounterEngine e = CaravanEncounters.engine();
        if (mock == null) { ctx.getSource().sendFailure(Component.literal("mock provider not active")); return 0; }
        mock.clear();
        if (e != null) e.clearAll();
        ctx.getSource().sendSuccess(() -> Component.literal("mock graph + engine state cleared"), false);
        return 1;
    }
    /** {@code firstcontract <player> land|sea (edge <edge> | at <pos>) [family]}: what a contract runs on its first haul. */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> firstContractKind(String kind) {
        String edgeKind = kind.equals("sea") ? "WATER" : "ROAD";
        return Commands.literal(kind)
                .then(Commands.literal("edge")
                        .then(Commands.argument("edge", StringArgumentType.string())
                                .executes(c -> firstContract(c, edgeKind, true, null))
                                .then(Commands.argument("family", StringArgumentType.word())
                                        .executes(c -> firstContract(c, edgeKind, true, StringArgumentType.getString(c, "family"))))))
                .then(Commands.literal("at")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> firstContract(c, edgeKind, false, null))
                                .then(Commands.argument("family", StringArgumentType.word())
                                        .executes(c -> firstContract(c, edgeKind, false, StringArgumentType.getString(c, "family"))))));
    }

    private static int firstContract(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String edgeKind,
                                     boolean onEdge, String family) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
        String spec = io.github.connerkward.caravanencounters.api.CaravanEncountersApi.firstContractSpec(edgeKind);
        EncounterEngine.ArmResult r = onEdge
                ? e.armForPlayer(p, spec, StringArgumentType.getString(ctx, "edge"),
                        io.github.connerkward.caravanencounters.api.CaravanEncountersApi.FIRST_CONTRACT_FRACTION, family)
                : e.armForPlayerAt(p, spec, BlockPosArgument.getBlockPos(ctx, "pos"), family);
        return report(ctx, r);
    }

    private static int armFor(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, boolean onEdge)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
        String spec = StringArgumentType.getString(ctx, "spec").trim();
        EncounterEngine.ArmResult r = onEdge
                ? e.armForPlayer(p, spec, StringArgumentType.getString(ctx, "edge"), DoubleArgumentType.getDouble(ctx, "fraction"), null)
                : e.armForPlayerAt(p, spec, BlockPosArgument.getBlockPos(ctx, "pos"), null);
        return report(ctx, r);
    }

    private static int report(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, EncounterEngine.ArmResult r) {
        if (r.ok()) ctx.getSource().sendSuccess(() -> Component.literal(r.message()), false);
        else ctx.getSource().sendFailure(Component.literal("could not arm: " + r.message()));
        return r.ok() ? 1 : 0;
    }

    private static int arms(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        var list = e.playerArms();
        if (list.isEmpty()) ctx.getSource().sendSuccess(() -> Component.literal("no armed encounters"), false);
        for (var a : list) {
            ctx.getSource().sendSuccess(() -> Component.literal(" - " + a.specId() + " for " + a.player() + " at "
                    + a.pos().toShortString() + " edge=" + (a.edgeId().isEmpty() ? "-" : a.edgeId())
                    + " family=" + (a.family().isEmpty() ? "detect" : a.family()) + " expires@" + a.expiresTick()), false);
        }
        return list.size();
    }

    private static int disarm(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
        int n = e.disarm(p.getUUID());
        ctx.getSource().sendSuccess(() -> Component.literal("disarmed " + n + " for " + p.getGameProfile().getName()), false);
        return n;
    }

    /** Test helper: fire every arm of {@code player} now, wherever the player is. */
    private static int fireArmed(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        EncounterEngine e = CaravanEncounters.engine();
        if (e == null) { ctx.getSource().sendFailure(Component.literal("inert")); return 0; }
        ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
        int n = 0;
        for (var a : e.playerArms()) {
            if (!a.player().equals(p.getUUID())) continue;
            e.disarmOne(a);
            String out = e.fireArmed(a, p, p.serverLevel().getGameTime());
            ctx.getSource().sendSuccess(() -> Component.literal(a.specId() + ": " + out), false);
            n++;
        }
        if (n == 0) ctx.getSource().sendFailure(Component.literal("no arms for " + p.getGameProfile().getName()));
        return n;
    }
}
