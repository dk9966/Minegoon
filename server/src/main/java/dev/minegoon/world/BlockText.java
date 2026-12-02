package dev.minegoon.world;

import java.util.LinkedHashMap;
import java.util.Map;

/** Reads a block written the way the game writes it, such as "repeater[delay=2,facing=west]". */
public final class BlockText {

    private BlockText() {
    }

    /** The block without its states: "repeater". */
    public static String name(String data) {
        int bracket = data.indexOf('[');
        return bracket < 0 ? data : data.substring(0, bracket);
    }

    /** The states, in the order written: delay=2, facing=west. */
    public static Map<String, String> states(String data) {
        Map<String, String> states = new LinkedHashMap<>();
        int bracket = data.indexOf('[');
        if (bracket < 0 || !data.endsWith("]")) {
            return states;
        }
        for (String pair : data.substring(bracket + 1, data.length() - 1).split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                states.put(pair.substring(0, equals).strip(), pair.substring(equals + 1).strip());
            }
        }
        return states;
    }
}
