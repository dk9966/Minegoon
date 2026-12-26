package dev.minegoon.trips;

/** Success of a mined stair run is measured by actual y change, not steps attempted. */
public final class TunnelerStairProgressPolicy {

    private TunnelerStairProgressPolicy() {
    }

    public static boolean madeDescentProgress(int startFeetY, int endFeetY) {
        return endFeetY < startFeetY;
    }

    public static boolean madeAscentProgress(int startFeetY, int endFeetY) {
        return endFeetY > startFeetY;
    }
}