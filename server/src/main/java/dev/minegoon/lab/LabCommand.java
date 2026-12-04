package dev.minegoon.lab;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dev.minegoon.jobs.Results;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Pos;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.World;
import org.bukkit.command.CommandSender;

/**
 * /minegoon [lane world] lab ...: what the test harness asks of a lab server.
 * Main thread. Answers that take a while are worked out on their own thread and
 * go to results.jsonl, where the harness already waits for a trip's end.
 *
 * <pre>
 * lab trace start id      record this lane's trip into traces/id.jsonl
 * lab trace stop
 * lab snap [why]          keep the ground around the helper now
 * lab course id           put a kept course back and the helper in it
 * lab measure x y z x y z [reach]
 *                         the walkable length between two blocks, or to within reach of the second
 * lab sites file          places that suit the query in that file
 * </pre>
 */
public final class LabCommand {

    private final Helper helper;
    private final Trace trace;
    private final Courses courses;
    private final Survey survey;
    private final Sites sites;
    private final Results results;
    private final Path folder;
    private final Path data;
    private final Logger log;
    private final Gson gson = new Gson();

    /** {@code folder} is this helper's own; {@code data} the plugin's, where query files are read. */
    public LabCommand(Helper helper, Trace trace, Courses courses, Survey survey, Sites sites,
                      Results results, Path folder, Path data, Logger log) {
        this.helper = helper;
        this.trace = trace;
        this.courses = courses;
        this.survey = survey;
        this.sites = sites;
        this.results = results;
        this.folder = folder;
        this.data = data;
        this.log = log;
    }

    public void handle(CommandSender sender, String[] args) {
        String verb = args.length == 0 ? "" : args[0];
        try {
            switch (verb) {
                case "trace" -> trace(sender, Arrays.copyOfRange(args, 1, args.length));
                case "snap" -> {
                    courses.snap(args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length))
                        : "by hand", Map.of());
                    sender.sendMessage("Snapping the ground around " + helper.name() + ".");
                }
                case "course" -> course(sender, args);
                case "measure" -> measure(sender, args);
                case "sites" -> sites(sender, args);
                default -> sender.sendMessage("Usage: lab trace start <id> | trace stop | snap [why] | course <id>"
                    + " | measure <x y z x y z> [reach] | sites <file>");
            }
        } catch (IOException e) {
            sender.sendMessage("Lab " + verb + " failed: " + e.getMessage());
        }
    }

    private void trace(CommandSender sender, String[] args) throws IOException {
        if (args.length == 2 && args[0].equals("start") && args[1].matches("[A-Za-z0-9_.-]+")) {
            courses.clear();
            Path file = folder.resolve("traces").resolve(args[1] + ".jsonl");
            trace.start(file, args[1], helper.player().getWorld().getName());
            sender.sendMessage("Tracing " + args[1] + " to " + file + ".");
        } else if (args.length == 1 && args[0].equals("stop")) {
            trace.stop();
            sender.sendMessage("Trace stopped.");
        } else {
            sender.sendMessage("Usage: lab trace start <id> | lab trace stop");
        }
    }

    private void course(CommandSender sender, String[] args) throws IOException {
        if (args.length != 2) {
            sender.sendMessage("Usage: lab course <id>");
            return;
        }
        sender.sendMessage(courses.place(args[1]));
    }

    private void measure(CommandSender sender, String[] args) {
        int[] numbers = Arrays.stream(args, 1, args.length).filter(part -> part.matches("-?\\d+"))
            .mapToInt(Integer::parseInt).toArray();
        boolean reach = args.length == 8 && args[7].equals("reach");
        if (args.length != (reach ? 8 : 7) || numbers.length != 6) {
            sender.sendMessage("Usage: lab measure <x y z x y z> [reach]");
            return;
        }
        Pos from = new Pos(numbers[0], numbers[1], numbers[2]);
        Pos to = new Pos(numbers[3], numbers[4], numbers[5]);
        World world = helper.player().getWorld();
        Thread.ofVirtual().name("minegoon-measure").start(() -> {
            try {
                results.lab("measure", survey.measure(world, from, to, reach));
            } catch (RuntimeException e) {
                log.warning("Could not measure " + from + " to " + to + ": " + e.getMessage());
                results.lab("measure", Map.of("from", Trace.at(from), "to", Trace.at(to), "error",
                    String.valueOf(e.getMessage())));
            }
        });
        sender.sendMessage("Measuring " + from + " to " + to + ".");
    }

    private void sites(CommandSender sender, String[] args) throws IOException {
        if (args.length != 2) {
            sender.sendMessage("Usage: lab sites <file>");
            return;
        }
        Path file = data.resolve(args[1]).normalize();
        if (!file.startsWith(data) || !Files.exists(file)) {
            sender.sendMessage("No query file " + args[1] + " in " + data + ".");
            return;
        }
        Sites.Query query;
        try {
            query = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), Sites.Query.class);
        } catch (JsonParseException e) {
            sender.sendMessage("Could not read " + args[1] + ": " + e.getMessage());
            return;
        }
        World world = helper.player().getWorld();
        Thread.ofVirtual().name("minegoon-sites").start(() -> {
            try {
                results.lab("sites", sites.find(world, query));
            } catch (RuntimeException e) {
                log.warning("Could not search for " + query.id() + ": " + e.getMessage());
                results.lab("sites", Map.of("id", query.id(), "error", String.valueOf(e.getMessage())));
            }
        });
        sender.sendMessage("Searching for " + query.id() + ".");
    }
}
