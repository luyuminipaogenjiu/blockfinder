package com.blockfinder.client;

import com.blockfinder.BlockFinder;

/**
 * A tiny one-slot notification used for "rare target found" alerts.
 */
public final class Alerts {

    private static final long DURATION_MS = 6000L;

    private static String message;
    private static long expiresAt;
    private static boolean soundPending;

    private Alerts() {
    }

    public static void push(String text) {
        message = text;
        expiresAt = System.currentTimeMillis() + DURATION_MS;
        soundPending = BlockFinder.CONFIG.alertSound;
    }

    /** Same slot, but without the sound (used for quick-add confirmations). */
    public static void pushQuiet(String text) {
        message = text;
        expiresAt = System.currentTimeMillis() + 2500L;
    }

    /** Current alert text, or null when it expired. */
    public static String message() {
        return message != null && System.currentTimeMillis() < expiresAt ? message : null;
    }

    /** Milliseconds left, used for the blink. */
    public static long remaining() {
        return Math.max(0L, expiresAt - System.currentTimeMillis());
    }

    /** True once per alert when a sound should be played. */
    public static boolean consumeSound() {
        boolean pending = soundPending;
        soundPending = false;
        return pending;
    }
}
