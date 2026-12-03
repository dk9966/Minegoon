package dev.minegoon.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Turns a chat line into one command. "get me a few diamonds" and "!get 5 diamond"
 * are the same get. A ! line may carry extra words. A plain sentence has to be
 * just the command, so the rest of chat is left alone.
 *
 * <p>Counts match the ones the model is told, so a sentence means the same thing
 * either way: "a few" is 3, "some" is 8, "a stack" is 64. A give with no count,
 * such as "give me your carrots", is for all the helper holds of it.
 */
final class Plain {

    /** what is the item to get, or the new name. */
    record Order(String verb, int number, String what) {
    }

    static final int ALL = 0;

    private static final Set<String> LEADING = Set.of(
        "please", "hey", "hi", "hello", "yo", "ok", "okay", "um", "can", "could", "would", "will", "you", "just", "now");

    private static final Set<String> GET_SKIP = Set.of(
        "me", "us", "please", "the", "of", "my", "your", "to", "for", "just", "now");

    /** "give it back", "give me all your carrots": with no item left, it is what the last task got. */
    private static final Set<String> GIVE_SKIP = Set.of(
        "me", "us", "please", "the", "of", "my", "your", "to", "for", "just", "now",
        "all", "it", "them", "that", "those", "back", "over", "here");

    private static final Set<String> TAIL = Set.of(
        "here", "over", "now", "please", "me", "it", "that", "to", "the", "up", "back", "around", "nearby", "again");

    private static final Set<String> ZONE_SKIP = Set.of(
        "please", "me", "the", "this", "area", "nearby", "around", "here", "blocks", "block", "radius", "of");

    /** What a chore may name besides its area: "feed the cows", "replant my wheat". */
    private static final Set<String> CHORE_SKIP = Stream.concat(ZONE_SKIP.stream(), Stream.of(
        "my", "our", "your", "all", "farm", "field", "crops", "crop", "plants", "wheat", "carrots", "potatoes",
        "beetroots", "wart", "nether", "animals", "animal", "them", "cows", "sheep", "pigs", "chickens"))
        .collect(Collectors.toUnmodifiableSet());

    /** The brakes: they act at once and every time, never waiting on a model. */
    private static final Set<String> CONTROLS = Set.of("stop", "pause", "resume", "come");

    /** Any of these after watch asks for the view from behind: "watch in third person", "watch me from behind". */
    private static final Set<String> THIRD_PERSON = Set.of("third", "3rd", "behind", "chase");

    /** Words that look like a get but are not an item, so plain chat is not stolen. */
    private static final Set<String> NOT_ITEM = Set.of("it", "that", "this", "them", "something", "stuff", "things");

    private static final Set<String> RENAME_SKIP = Set.of("yourself", "you", "to", "as", "please");

    private Plain() {
    }

    /** strict is for a ! line: extra words are ignored instead of rejecting the line. */
    static Optional<Order> read(String line, List<String> names, boolean strict) {
        List<String> typed = words(line);
        List<String> words = typed.stream().map(Plain::lower).toList();
        int at = skipLeading(words, names);
        if (at >= words.size()) {
            return Optional.empty();
        }
        String verb = canonical(words.get(at));
        if (verb == null) {
            return Optional.empty();
        }
        List<String> rest = words.subList(at + 1, words.size());
        if (verb.equals("watch") && rest.stream().anyMatch(THIRD_PERSON::contains)) {
            return Optional.of(new Order("chase", 0, ""));
        }
        return switch (verb) {
            case "get" -> readItem(verb, rest, GET_SKIP, 1, strict);
            case "give" -> readItem(verb, rest, GIVE_SKIP, ALL, strict);
            case "protect", "allow" -> readArea(verb, rest, strict, ZONE_SKIP);
            case "farm", "feed" -> readArea(verb, rest, strict, CHORE_SKIP);
            case "rename" -> readRename(typed.subList(at + 1, typed.size()), strict);
            default -> readSimple(verb, rest, strict);
        };
    }

    static boolean isControl(String line, List<String> names) {
        return read(line, names, false).map(order -> CONTROLS.contains(order.verb())).orElse(false);
    }

    private static Optional<Order> readItem(String verb, List<String> rest, Set<String> skip, int count,
                                            boolean strict) {
        List<String> words = new ArrayList<>();
        for (String word : rest) {
            if (!skip.contains(word)) {
                words.add(word);
            }
        }
        if (words.isEmpty()) {
            return Optional.of(new Order(verb, count, ""));
        }
        int start = 0;
        int end = words.size();
        int taken = quantityLength(words, 0);
        if (taken > 0) {
            count = quantity(words, 0, taken);
            start = taken;
        } else if (words.size() > 1 && isNumber(words.get(words.size() - 1))) {
            count = Integer.parseInt(words.get(words.size() - 1));
            end--;
        }
        List<String> item = words.subList(start, end);
        if (!strict && item.stream().anyMatch(NOT_ITEM::contains)) {
            return Optional.empty();
        }
        return Optional.of(new Order(verb, count, String.join(" ", item)));
    }

    /** An order for a circle around the speaker, with an optional radius. */
    private static Optional<Order> readArea(String verb, List<String> rest, boolean strict, Set<String> skip) {
        int radius = 0;
        for (String word : rest) {
            if (radius == 0 && isNumber(word)) {
                radius = Integer.parseInt(word);
            } else if (!strict && !skip.contains(word)) {
                return Optional.empty();
            }
        }
        return Optional.of(new Order(verb, radius, ""));
    }

    /** The name keeps its capitals: "rename yourself to Bob" and "!rename Bob" are the same. */
    private static Optional<Order> readRename(List<String> rest, boolean strict) {
        List<String> names = rest.stream()
            .filter(word -> !RENAME_SKIP.contains(word.toLowerCase(Locale.ROOT)))
            .toList();
        if (!strict && names.size() > 1) {
            return Optional.empty();
        }
        return Optional.of(new Order("rename", 0, String.join(" ", names)));
    }

    private static Optional<Order> readSimple(String verb, List<String> rest, boolean strict) {
        if (!strict && rest.stream().anyMatch(word -> !TAIL.contains(word))) {
            return Optional.empty();
        }
        return Optional.of(new Order(verb, 0, ""));
    }

    /** grab, fetch, and bring are get; hand is give; harvest, replant, and tend are farm; breed is feed. Everything else keeps its own word. */
    private static String canonical(String word) {
        return switch (word) {
            case "get", "grab", "fetch", "bring" -> "get";
            case "give", "hand" -> "give";
            case "farm", "harvest", "replant", "tend" -> "farm";
            case "feed", "breed" -> "feed";
            case "come", "status", "inventory", "effects", "stop", "pause", "resume", "protect", "allow", "watch",
                "chase", "free", "back", "help", "plan", "rename", "mobfarm" -> word;
            case "inv" -> "inventory";
            case "effect" -> "effects";
            default -> null;
        };
    }

    private static int quantityLength(List<String> words, int at) {
        if (at >= words.size()) {
            return 0;
        }
        String word = words.get(at);
        if (isNumber(word) || word.equals("few") || word.equals("couple") || word.equals("some") || word.equals("stack")) {
            return 1;
        }
        if (word.equals("a") || word.equals("an") || word.equals("one")) {
            if (at + 1 < words.size()) {
                String next = words.get(at + 1);
                if (next.equals("few") || next.equals("couple") || next.equals("stack")) {
                    return 2;
                }
            }
            return 1;
        }
        return 0;
    }

    private static int quantity(List<String> words, int at, int taken) {
        String word = taken == 2 ? words.get(at + 1) : words.get(at);
        return switch (word) {
            case "few" -> 3;
            case "couple" -> 2;
            case "some" -> 8;
            case "stack" -> 64;
            case "a", "an", "one" -> 1;
            default -> Integer.parseInt(word);
        };
    }

    private static int skipLeading(List<String> words, List<String> names) {
        List<List<String>> phrases = names.stream()
            .map(name -> words(name).stream().map(Plain::lower).toList())
            .filter(phrase -> !phrase.isEmpty())
            .toList();
        int i = 0;
        while (i < words.size()) {
            int at = i;
            Optional<List<String>> name = phrases.stream().filter(phrase -> matches(words, at, phrase)).findFirst();
            if (name.isPresent()) {
                i += name.get().size();
            } else if (LEADING.contains(words.get(i))) {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    private static boolean matches(List<String> words, int at, List<String> phrase) {
        if (at + phrase.size() > words.size()) {
            return false;
        }
        for (int i = 0; i < phrase.size(); i++) {
            if (!words.get(at + i).equals(phrase.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** As typed, without punctuation around them. An underscore stays: player names may have one. */
    private static List<String> words(String line) {
        String text = line.trim();
        if (text.startsWith("!")) {
            text = text.substring(1);
        }
        List<String> out = new ArrayList<>();
        for (String raw : text.trim().split("\\s+")) {
            String word = raw.replaceAll("^[^A-Za-z0-9_]+|[^A-Za-z0-9_]+$", "");
            if (!word.isEmpty()) {
                out.add(word);
            }
        }
        return out;
    }

    private static String lower(String word) {
        return word.toLowerCase(Locale.ROOT);
    }

    private static boolean isNumber(String word) {
        return word.matches("\\d{1,6}");
    }
}
