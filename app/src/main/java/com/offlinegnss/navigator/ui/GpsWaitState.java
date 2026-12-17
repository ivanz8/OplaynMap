package com.offlinegnss.navigator.ui;

/**
 * Decides what the GPS status chip says while the phone waits for a position fix.
 * Pure Java (no Android classes) so the timing rules can be checked on their own.
 */
public final class GpsWaitState {
    public enum Stage {
        /** Nothing to show (a warm start that locks within a few seconds never flashes a message). */
        HIDDEN,
        /** No satellite count yet: say that the first fix can take up to a minute. */
        STARTING,
        /** Satellites are being heard: show how many. */
        SEARCHING,
        /** 20 s or more, 1 to 3 satellites: keep going, stay outdoors. */
        STILL_SEARCHING,
        /** 20 s or more, 4 or more satellites: the fix is about to come. */
        ALMOST,
        /** 20 s or more and the phone cannot report satellite counts. */
        STILL_NO_COUNT,
        /** 20 s or more and no satellite heard: probably indoors. */
        NO_SATELLITES,
        /** More than a minute without a fix. */
        SLOW,
        /** A fix existed earlier in this run and has now gone silent. */
        LOST
    }

    public static final long SHOW_AFTER_MS = 3_000L;
    public static final long LONG_WAIT_MS = 20_000L;
    public static final long VERY_LONG_WAIT_MS = 60_000L;
    public static final int ENOUGH_SATELLITES = 4;

    private GpsWaitState() {}

    /**
     * @param waitedMs             time since the wait began
     * @param satellites           satellites currently heard (signal present)
     * @param satelliteStatusKnown true once the phone has reported satellite status at least once
     * @param hadFixBefore         true if a position fix already existed earlier in this run
     * @param showNow              true to skip the short silent period (for example after a tap on Locate)
     */
    public static Stage stageFor(long waitedMs, int satellites, boolean satelliteStatusKnown,
                                 boolean hadFixBefore, boolean showNow) {
        if (waitedMs < SHOW_AFTER_MS && !showNow) return Stage.HIDDEN;
        if (hadFixBefore) return Stage.LOST;
        if (waitedMs >= VERY_LONG_WAIT_MS) return Stage.SLOW;
        if (waitedMs < LONG_WAIT_MS) {
            return satelliteStatusKnown && satellites > 0 ? Stage.SEARCHING : Stage.STARTING;
        }
        if (!satelliteStatusKnown) return Stage.STILL_NO_COUNT;
        if (satellites <= 0) return Stage.NO_SATELLITES;
        return satellites >= ENOUGH_SATELLITES ? Stage.ALMOST : Stage.STILL_SEARCHING;
    }
}
