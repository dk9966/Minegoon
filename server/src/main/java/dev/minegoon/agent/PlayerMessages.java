package dev.minegoon.agent;

import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Task;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plain English chat for players; internal reasons stay in mission logs. */
public final class PlayerMessages {

    private static final Pattern TURNS = Pattern.compile("I used all (\\d+) turns");
    private static final Pattern RETHINK = Pattern.compile("I needed to rethink more than (\\d+) times");
    private static final Pattern MINUTES = Pattern.compile("it has taken more than (\\d+) minutes");
    private static final Pattern TWICE = Pattern.compile("(.+) failed twice the same way: (.+)");
    private static final Pattern STATUS_DUMP = Pattern.compile(
        "(?i)(health\\s*\\d|food\\s*\\d|hunger|nearby\\s+(mob|monster|hostile)|\\d+\\s+hostile)");
    private static final Pattern TOOL_NAME = Pattern.compile("\\b([a-z][a-z0-9]*(?:_[a-z0-9]+)+)\\b");

    private PlayerMessages() {
    }

    /** One opening line when a mission plan is saved. */
    public static String missionOpening(Mission mission, String firstAim) {
        String request = mission.request() == null ? "" : mission.request().trim();
        String ack = naturalAck(request);
        if (ack != null) {
            return ack;
        }
        String aim = firstAim == null || firstAim.isBlank() ? request : firstAim.trim();
        if (aim.endsWith(".")) {
            aim = aim.substring(0, aim.length() - 1);
        }
        if (aim.isBlank() || aim.length() > 80 || aim.matches("(?i).*(\\d+\\s+oak[_ ]plank|enough plank).*")) {
            return "On it.";
        }
        return "On it — " + aim + ".";
    }

    static String naturalAck(String request) {
        if (request == null || request.isBlank()) {
            return "On it.";
        }
        String lower = request.toLowerCase(Locale.ROOT);
        if (lower.contains("shelter") || lower.contains("enclosed") && lower.contains("wall")) {
            return "On it — building your starter shelter.";
        }
        if (lower.contains("follow") && (lower.contains("marker") || lower.contains("patrol"))) {
            return "On it — I'll keep up with the marker.";
        }
        if (lower.contains("bridge") && lower.contains("gap")) {
            return "On it — bridging the gap.";
        }
        if (lower.contains("wheat") || lower.contains("farmland") || lower.contains("till") && lower.contains("plant")) {
            return "On it — setting up the farm plot.";
        }
        if (lower.contains("zombie") || lower.contains("defend") || lower.contains("sixteen blocks")) {
            return "On it — holding the area.";
        }
        Matcher logs = Pattern.compile("(\\d+)\\s+oak\\s+log").matcher(lower);
        if (logs.find()) {
            return "On it — grabbing " + logs.group(1) + " oak logs for you.";
        }
        if (lower.contains("chop") && lower.contains("log")) {
            return "On it — grabbing those oak logs for you.";
        }
        if (lower.contains("hand them") || lower.contains("bring_back") || lower.contains("deliver")) {
            return "On it.";
        }
        return null;
    }

    public static String missionStopped(Mission mission, String internalReason) {
        return polishFinish("I couldn't finish " + chatSubject(mission) + ": " + explainLimit(internalReason) + ".");
    }

    /** Short player-facing label; never the full quoted task prompt. */
    static String chatSubject(Mission mission) {
        if (mission == null) {
            return "that";
        }
        String request = mission.request() == null ? "" : mission.request().trim();
        String ack = naturalAck(request);
        if (ack != null && ack.startsWith("On it — ")) {
            String shortLabel = ack.substring("On it — ".length()).replaceAll("\\.$", "");
            if (!shortLabel.isBlank() && shortLabel.length() <= 72) {
                return shortLabel;
            }
        }
        String lower = request.toLowerCase(Locale.ROOT);
        if (lower.contains("shelter") || lower.contains("enclosed") && lower.contains("wall")) {
            return "building the shelter";
        }
        if (lower.contains("follow") && lower.contains("marker")) {
            return "keeping up with the marker";
        }
        if (lower.contains("wheat") || lower.contains("farmland") || lower.contains("till")) {
            return "the farm plot";
        }
        if (request.length() <= 48 && !request.contains("\n")) {
            return "\"" + request + "\"";
        }
        return "that";
    }

    public static String workStopped(String what, String internalReason) {
        String subject = what == null || what.isBlank() ? "that" : what;
        if (internalReason == null || internalReason.isBlank() || internalReason.contains("stopped by a player")) {
            return "Stopped " + subject + ".";
        }
        if (looksLikeHarnessReason(internalReason) || internalReason.contains("timeout")
            || internalReason.contains("took more than")) {
            return timeoutChat(subject);
        }
        String explained = explainLimit(internalReason);
        if (explained.equals(internalReason) && looksLikeInternalError(internalReason)) {
            return "Stopped " + subject + " — something went wrong on my side.";
        }
        return polishFinish("Stopped " + subject + ": " + explained + ".");
    }

    public static String unexpectedFailure() {
        return "Something went wrong on my side — I'm okay, but I need to try again.";
    }

    /** Strips raw block coordinates from model finish lines; does not change meaning. */
    public static String polishFinish(String summary) {
        if (summary == null || summary.isBlank()) {
            return summary;
        }
        String cleaned = humanizeToolNames(summary.trim());
        cleaned = stripCoordinateClauses(cleaned);
        cleaned = cleaned
            .replaceAll("(?i)handed them over with bringing them back", "handed them over")
            .replaceAll("(?i)with bringing them back", "")
            .replaceAll("\\s+,", ",")
            .replaceAll(",\\s*\\.", ".")
            .replaceAll("\\b(at|of|near|within)\\s+(?:the\\s+)?(?:start(?:\\s+point)?\\s+)?,\\s*", "$1 ")
            .replaceAll("\\(\\s*\\)", "")
            .replaceAll("\\s+\\)", "")
            .replaceAll("\\(\\s+", "(")
            .replaceAll("\\s+\\.", ".")
            .replaceAll("\\s{2,}", " ")
            .trim();
        if (cleaned.endsWith(",") || cleaned.endsWith("—")) {
            if (cleaned.endsWith(",")) {
                cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
            }
            if (cleaned.endsWith("—")) {
                cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
            }
        }
        return cleaned.isEmpty() ? summary.trim() : cleaned;
    }

    /** Removes parenthesized and bare x y z triples while keeping sentences grammatical. */
    static String stripCoordinateClauses(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String out = text.replaceAll("\\(-?\\d+,\\s*-?\\d+,\\s*-?\\d+\\)", "");
        out = out.replaceAll("\\(-?\\d+\\s+-?\\d+\\s+-?\\d+\\)", "");
        out = out.replaceAll("(?i)\\bat\\s+-?\\d+\\s+-?\\d+\\s+-?\\d+\\b", "");
        out = out.replaceAll("(?i)\\s+of\\s+-?\\d+\\s+-?\\d+\\s+-?\\d+\\b", "");
        out = out.replaceAll("\\s-?\\d+\\s+-?\\d+\\s+-?\\d+\\.", ".");
        out = out.replaceAll("(?i)\\bblocks of\\s+\\.", "blocks.");
        out = out.replaceAll("\\bof\\s+\\.", ".");
        out = out.replaceAll("(?i)\\b(near|at)\\s+\\.", "$1.");
        out = out.replaceAll("\\s+,\\s*([;.])", "$1");
        out = out.replaceAll("\\s+\\)", "");
        out = out.replaceAll("\\s+([;.])", "$1");
        return out.trim();
    }

    private static String timeoutChat(String subject) {
        String text = subject == null ? "" : subject.trim();
        if (text.startsWith("\"") && text.endsWith("\"") && text.length() > 2) {
            text = text.substring(1, text.length() - 1);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("bridge") && lower.contains("gap")) {
            return "I ran out of time finishing the bridge — want me to keep going?";
        }
        if (lower.contains("shelter") || lower.contains("enclosed")) {
            return "I ran out of time on the shelter — want me to keep building?";
        }
        if (lower.contains("farmland") || lower.contains("wheat") || lower.contains("plant")) {
            return "I ran out of time on the farm plot — want me to try again?";
        }
        if (lower.contains("follow") || lower.contains("marker")) {
            return "I ran out of time keeping up — want me to try again?";
        }
        if (text.isBlank()) {
            return "I ran out of time on that — want me to try again?";
        }
        return "I ran out of time on that — want me to try again?";
    }

    private static boolean looksLikeHarnessReason(String reason) {
        String lower = reason.toLowerCase(Locale.ROOT);
        return lower.contains("harness")
            || lower.startsWith("trip ") && lower.contains("timeout")
            || lower.contains("overair=")
            || lower.contains("interior air")
            || (lower.contains("blocks from") && lower.contains("anchor"))
            || lower.contains("harness hostile");
    }

    private static boolean looksLikeInternalError(String reason) {
        if (reason == null || reason.isBlank()) {
            return false;
        }
        String lower = reason.toLowerCase(Locale.ROOT);
        return lower.contains("exception") || lower.contains("isn't a block type")
            || lower.contains("illegalargument") || lower.contains("at dev.minegoon");
    }

    public static String explainLimit(String reason) {
        if (reason == null || reason.isBlank()) {
            return "something went wrong";
        }
        if (looksLikeHarnessReason(reason) || reason.toLowerCase(Locale.ROOT).contains("timeout")) {
            return "this took too long";
        }
        if (looksLikeStatusDump(reason)) {
            return shelterOrGenericFailure(reason);
        }
        if (looksLikeInternalError(reason)) {
            return "something went wrong on my side";
        }
        Matcher rethink = RETHINK.matcher(reason);
        if (rethink.matches()) {
            return "I kept hitting the same problems and needed a fresh approach";
        }
        Matcher turns = TURNS.matcher(reason);
        if (turns.matches()) {
            return "this needed more steps than I can take on one request";
        }
        Matcher minutes = MINUTES.matcher(reason);
        if (minutes.matches()) {
            return "this is taking too long";
        }
        Matcher twice = TWICE.matcher(reason);
        if (twice.matches()) {
            return twice.group(1) + " failed the same way twice (" + twice.group(2).toLowerCase(Locale.ROOT) + ")";
        }
        if (reason.startsWith("the model could not be reached")) {
            return "I couldn't reach my reasoning service";
        }
        if (reason.startsWith("something went wrong on my side")) {
            return "something broke on my side";
        }
        return polishFinish(reason);
    }

    private static boolean looksLikeStatusDump(String reason) {
        return reason != null && STATUS_DUMP.matcher(reason).find();
    }

    private static String shelterOrGenericFailure(String reason) {
        String lower = reason.toLowerCase(Locale.ROOT);
        if (lower.contains("shelter") || lower.contains("hollow") || lower.contains("enclosed")) {
            return "I couldn't get the shelter built in time";
        }
        return "I hit trouble and had to stop";
    }

    static String humanizeToolNames(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        Matcher tool = TOOL_NAME.matcher(text);
        StringBuffer out = new StringBuffer();
        while (tool.find()) {
            String replacement = friendlyTool(tool.group(1));
            tool.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        tool.appendTail(out);
        return out.toString();
    }

    private static String friendlyTool(String snake) {
        return switch (snake.toLowerCase(Locale.ROOT)) {
            case "bring_back" -> "bringing them back";
            case "build_hollow_box" -> "building the shelter";
            case "bridge_gap" -> "bridging";
            case "setup_crop_plot" -> "the farm plot";
            case "till_soil" -> "tilling";
            case "plant_crop" -> "planting";
            case "defend_zone" -> "holding the area";
            case "follow_entity" -> "keeping up";
            default -> snake.replace('_', ' ');
        };
    }

    private static final Pattern MISSION_VERB = Pattern.compile(
        "(^|\\s)(build|kill|follow|bridge|plant|defend|chop|deliver|shelter|crop|bring|mine)\\b",
        Pattern.CASE_INSENSITIVE);

    /** True when a fast reaction would duplicate a full mission acknowledgement. */
    public static boolean skipInstantReaction(String playerLine) {
        if (playerLine == null || playerLine.isBlank()) {
            return false;
        }
        String lower = playerLine.toLowerCase(Locale.ROOT);
        if (lower.contains("?") && !lower.contains("can you") && !lower.contains("could you")) {
            return false;
        }
        if (lower.startsWith("get ") || lower.contains(" get ")) {
            return false;
        }
        Matcher verb = MISSION_VERB.matcher(lower);
        return verb.find();
    }

    public static String taskStopped(Task task, String reason) {
        return workStopped(task.describe(), reason);
    }
}