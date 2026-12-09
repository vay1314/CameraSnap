package io.github.vay1314.camerasnap;

import android.view.KeyEvent;

final class ShortcutOptions {
    static final int HOLD_DOWN = 0, TOGGLE_UP = 1, TOGGLE_DOWN = 2;

    static int normalize(int value) {
        return value == TOGGLE_UP || value == TOGGLE_DOWN ? value : HOLD_DOWN;
    }

    static boolean isToggle(int value) { return normalize(value) != HOLD_DOWN; }

    static int keyCode(int value) {
        return normalize(value) == TOGGLE_UP ? KeyEvent.KEYCODE_VOLUME_UP : KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    static int duration(int value, int milliseconds) {
        if (milliseconds >= 100 && milliseconds <= 3000) return milliseconds;
        return isToggle(value) ? 1000 : 0;
    }

    static String durationKey(int value) {
        return switch (normalize(value)) {
            case TOGGLE_UP -> "shortcut_toggle_up_ms";
            case TOGGLE_DOWN -> "shortcut_toggle_down_ms";
            default -> "shortcut_hold_down_ms";
        };
    }

    static long holdMs(int value, long longPressTimeout) { return holdMs(value, 0, longPressTimeout); }

    static long holdMs(int value, int configuredMs, long longPressTimeout) {
        int milliseconds = duration(value, configuredMs);
        return milliseconds == 0 ? longPressTimeout : milliseconds;
    }

    static int stopHint(int value) {
        return switch (normalize(value)) {
            case TOGGLE_UP -> R.string.notification_stop_toggle;
            case TOGGLE_DOWN -> R.string.notification_stop_toggle_down;
            default -> R.string.notification_stop_hint;
        };
    }

    static int recordingHint(int value) {
        return switch (normalize(value)) {
            case TOGGLE_UP -> R.string.video_recording_toggle_timed;
            case TOGGLE_DOWN -> R.string.video_recording_toggle_down_timed;
            default -> R.string.video_recording;
        };
    }
}
