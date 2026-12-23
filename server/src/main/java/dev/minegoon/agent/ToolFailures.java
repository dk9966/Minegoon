package dev.minegoon.agent;

/** Consistent tool refusal text when exceptions omit a message. */
public final class ToolFailures {

    private ToolFailures() {
    }

    public static String message(Throwable failure) {
        if (failure == null) {
            return "the action failed";
        }
        String text = failure.getMessage();
        if (text != null && !text.isBlank()) {
            return text;
        }
        return failure.getClass().getSimpleName().replace("Exception", "").toLowerCase() + " with no detail";
    }
}