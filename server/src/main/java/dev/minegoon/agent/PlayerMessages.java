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

    private PlayerMessages() {
    }

    /** One opening line when a mission plan is saved. */
    public static String missionOpening(Mission mission, String firstAim) {
        String aim = firstAim == null || firstAim.isBlank() ? mission.request() : firstAim.trim();
        if (aim.endsWith(".")) {
            aim = aim.substring(0, aim.length() - 1);
        }
        return "On it — " + aim + ".";
    }

    public static String missionStopped(Mission mission, String internalReason) {
        return "I couldn't finish " + mission.describe() + ": " + explainLimit(internalReason) + ".";
    }

    public static String workStopped(String what, String internalReason) {
        String subject = what == null || what.isBlank() ? "that" : what;
        if (internalReason == null || internalReason.isBlank() || internalReason.contains("stopped by a player")) {
            return "Stopped " + subject + ".";
        }
        if (looksLikeHarnessReason(internalReason) || internalReason.contains("timeout")
            || internalReason.contains("took more than")) {
            return "Ran out of time on " + subject + ".";
        }
        String explained = explainLimit(internalReason);
        if (explained.equals(internalReason) && looksLikeInternalError(internalReason)) {
            return "Stopped " + subject + " — something went wrong on my side.";
        }
        return "Stopped " + subject + ": " + explained + ".";
    }

    public static String unexpectedFailure() {
        return "Something went wrong on my side — I'm okay, but I need to try again.";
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
        return reason;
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