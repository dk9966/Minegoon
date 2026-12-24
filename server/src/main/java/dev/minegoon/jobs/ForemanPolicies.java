package dev.minegoon.jobs;

/** Small, testable rules for foreman task completion and recover. */
public final class ForemanPolicies {

    private ForemanPolicies() {
    }

    public static boolean goalSatisfied(int have, int count) {
        return have >= count;
    }

    public static boolean shouldRetryRecoverDroppedItems() {
        return false;
    }

    public static boolean craftJobStuckWhileGoalMet(int craftBaseline, int craftTimes, int craftYield, int held,
                                                    int taskCount) {
        boolean craftDone = held >= craftBaseline + craftTimes * craftYield;
        return !craftDone && goalSatisfied(held, taskCount);
    }
}