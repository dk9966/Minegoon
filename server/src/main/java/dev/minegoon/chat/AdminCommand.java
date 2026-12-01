package dev.minegoon.chat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.minegoon.actions.Receipt;
import dev.minegoon.agent.FrontDesk;
import dev.minegoon.agent.Toolbox;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Results;
import dev.minegoon.jobs.Worker;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.spawn.Helper;
import java.util.Arrays;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/**
 * /minegoon, for the console and operators: the same commands as chat, a
 * sentence for the front desk as if said in chat, one of the helper's tools
 * run by hand, recent results, and a reset for practice runs.
 */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of(
        "get", "status", "inventory", "stop", "pause", "resume", "come", "give", "protect", "allow", "watch", "chase", "free", "back",
        "ask", "tool", "plan", "results", "reset");

    private final Helper helper;
    private final Commands commands;
    private final FrontDesk desk;
    private final Worker worker;
    private final Toolbox<Commands.Speaker> tools;
    private final MissionBoard missions;
    private final Results results;
    private final Peek peek;
    private final boolean lab;

    public AdminCommand(Helper helper, Commands commands, FrontDesk desk, Worker worker,
                        Toolbox<Commands.Speaker> tools, MissionBoard missions, Results results, Peek peek,
                        boolean lab) {
        this.helper = helper;
        this.commands = commands;
        this.desk = desk;
        this.worker = worker;
        this.tools = tools;
        this.missions = missions;
        this.results = results;
        this.peek = peek;
        this.lab = lab;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            return false;
        }
        switch (args[0]) {
            case "ask" -> ask(sender, Arrays.copyOfRange(args, 1, args.length));
            case "inventory", "inv" -> inventory(sender);
            case "tool" -> tool(sender, Arrays.copyOfRange(args, 1, args.length));
            case "plan" -> worker.plan().forEach(sender::sendMessage);
            case "results" -> results(sender);
            case "reset" -> reset(sender);
            default -> commands.handle(speaker(sender), "!" + String.join(" ", args));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 ? SUBCOMMANDS.stream().filter(s -> s.startsWith(args[0])).toList() : List.of();
    }

    private void ask(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage: /minegoon ask <sentence>");
            return;
        }
        if (!desk.enabled()) {
            sender.sendMessage("Ask needs an OpenRouter key in config.yml.");
            return;
        }
        Commands.Speaker speaker = speaker(sender);
        String text = String.join(" ", args);
        Thread.ofVirtual().start(() -> desk.hear(speaker, text));
    }

    private void inventory(CommandSender sender) {
        if (sender instanceof Player) {
            commands.handle(speaker(sender), "!inventory");
            return;
        }
        peek.report().forEach(sender::sendMessage);
    }

    /** One tool, as the model would call it, with its receipt written to results.jsonl. */
    private void tool(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage: /minegoon tool <name> [json], such as tool mine {\"item\": \"oak_log\", \"count\": 4}");
            return;
        }
        JsonObject arguments;
        try {
            arguments = args.length == 1 ? new JsonObject()
                : JsonParser.parseString(String.join(" ", Arrays.copyOfRange(args, 1, args.length))).getAsJsonObject();
        } catch (RuntimeException notJson) {
            sender.sendMessage("The arguments must be a JSON object.");
            return;
        }
        ToolCall call = new ToolCall(args[0], arguments, null);
        Commands.Speaker speaker = speaker(sender);
        worker.drill("tool-" + args[0], () -> {
            Receipt receipt = Receipt.refused(call.name(), "Stopped before it finished.");
            try {
                receipt = tools.run(call, speaker);
            } finally {
                results.tool(new Results.ToolRun(call.name(), arguments.toString(), receipt.confirmed(),
                    receipt.observed()));
                sender.sendMessage(receipt.toString());
            }
        });
        sender.sendMessage("Running " + args[0] + ".");
    }

    private void results(CommandSender sender) {
        List<Mission> recent = missions.recent(10);
        if (recent.isEmpty()) {
            sender.sendMessage("No missions yet.");
        }
        for (Mission mission : recent) {
            sender.sendMessage("Mission #" + mission.id() + " " + mission.describe() + ": " + mission.status()
                + (mission.reason() == null ? "" : " (" + mission.reason() + ")") + ", turns " + mission.turns()
                + ", planner calls " + mission.strongCalls() + ", deaths " + mission.deaths()
                + ", cost $%.4f".formatted(mission.cost()));
        }
    }

    private void reset(CommandSender sender) {
        if (!lab) {
            sender.sendMessage("Reset only works on the practice server (lab: true in config.yml).");
            return;
        }
        worker.stop();
        helper.reset();
        sender.sendMessage("Helper reset to spawn.");
    }

    private Commands.Speaker speaker(CommandSender sender) {
        if (sender instanceof Player player) {
            return new Commands.Speaker(player.getUniqueId(), player.getName(), player.getLocation());
        }
        return new Commands.Speaker(null, sender.getName(), helper.online()
            ? helper.player().getLocation() : helper.spawnPoint());
    }
}
