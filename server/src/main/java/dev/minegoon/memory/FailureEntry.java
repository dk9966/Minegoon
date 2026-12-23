package dev.minegoon.memory;

/** One line in the failure index: what went wrong and what to try instead. */
public record FailureEntry(String actionKey, String situation, String causeClass, String lesson, int count,
                           long lastAt) {

    String line() {
        String fix = lesson.isBlank() ? "" : " Fix: " + lesson;
        return "AVOID " + actionKey + " when " + situation + " (" + causeClass + " x" + count + ")." + fix;
    }
}