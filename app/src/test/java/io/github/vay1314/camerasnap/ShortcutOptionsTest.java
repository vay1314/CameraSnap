package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShortcutOptionsTest {
    @Test public void existingSavedValuesKeepTheirMeaning() {
        assertEquals(ShortcutOptions.HOLD_DOWN, ShortcutOptions.normalize(0));
        assertEquals(ShortcutOptions.TOGGLE_UP, ShortcutOptions.normalize(1));
        assertFalse(ShortcutOptions.isToggle(0));
        assertTrue(ShortcutOptions.isToggle(1));
        assertEquals(25, ShortcutOptions.keyCode(0));
        assertEquals(24, ShortcutOptions.keyCode(1));
    }

    @Test public void downToggleHasItsOwnSavedValue() {
        assertEquals(2, ShortcutOptions.TOGGLE_DOWN);
        assertEquals(2, ShortcutOptions.normalize(2));
        assertTrue(ShortcutOptions.isToggle(2));
        assertEquals(25, ShortcutOptions.keyCode(2));
    }

    @Test public void invalidValuesKeepDefaultHoldBehavior() {
        for (int value : new int[]{-1, 3, Integer.MAX_VALUE}) {
            assertEquals(ShortcutOptions.HOLD_DOWN, ShortcutOptions.normalize(value));
            assertFalse(ShortcutOptions.isToggle(value));
            assertEquals(25, ShortcutOptions.keyCode(value));
            assertEquals(300, ShortcutOptions.holdMs(value, 300));
        }
    }

    @Test public void toggleThresholdDoesNotDependOnSystemLongPressTimeout() {
        for (long timeout : new long[]{300, 500, 1500}) {
            assertEquals(timeout, ShortcutOptions.holdMs(ShortcutOptions.HOLD_DOWN, timeout));
            assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_UP, timeout));
            assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_DOWN, timeout));
        }
    }

    @Test public void notificationAndRecordingHintsMatchActualButton() {
        assertEquals(R.string.notification_stop_hint, ShortcutOptions.stopHint(0));
        assertEquals(R.string.notification_stop_toggle, ShortcutOptions.stopHint(1));
        assertEquals(R.string.notification_stop_toggle_down, ShortcutOptions.stopHint(2));
        assertEquals(R.string.video_recording, ShortcutOptions.recordingHint(0));
        assertEquals(R.string.video_recording_toggle_timed, ShortcutOptions.recordingHint(1));
        assertEquals(R.string.video_recording_toggle_down_timed, ShortcutOptions.recordingHint(2));
    }

    @Test public void bothToggleOptionsContinueAfterReleaseAndStopOnSecondHold() {
        for (int option : new int[]{ShortcutOptions.TOGGLE_UP, ShortcutOptions.TOGGLE_DOWN}) {
            Runnable[] pending = new Runnable[1];
            int[] actions = new int[2];
            PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
                @Override public void schedule(Runnable task, long delayMs) {
                    assertEquals(1000, delayMs);
                    pending[0] = task;
                }
                @Override public void cancel(Runnable task) { pending[0] = null; }
            }, new PressGesture.Actions() {
                @Override public void start() { actions[0]++; }
                @Override public void stop() { actions[1]++; }
            });
            gesture.setToggle(ShortcutOptions.isToggle(option));
            gesture.down(ShortcutOptions.holdMs(option, 300));
            pending[0].run();
            gesture.release();
            assertEquals(1, actions[0]);
            assertEquals(0, actions[1]);
            gesture.down(ShortcutOptions.holdMs(option, 300));
            pending[0].run();
            gesture.release();
            assertEquals(1, actions[0]);
            assertEquals(1, actions[1]);
        }
    }
    @Test public void missingDurationsPreserveExistingBehavior() {
        assertEquals(0, ShortcutOptions.duration(ShortcutOptions.HOLD_DOWN, 0));
        assertEquals(750, ShortcutOptions.holdMs(ShortcutOptions.HOLD_DOWN, 0, 750));
        assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_DOWN, 0, 750));
        assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_UP, 0, 750));
    }

    @Test public void eachModeUsesItsConfiguredDurationInsteadOfSystemTimeout() {
        for (int option : new int[]{0, 1, 2}) {
            for (int milliseconds : new int[]{100, 350, 1000, 3000}) {
                assertEquals(milliseconds, ShortcutOptions.duration(option, milliseconds));
                assertEquals(milliseconds, ShortcutOptions.holdMs(option, milliseconds, 500));
            }
        }
    }

    @Test public void invalidDurationsFallBackWithoutInstantOrExcessiveTrigger() {
        for (int milliseconds : new int[]{Integer.MIN_VALUE, -1, 1, 99, 3001, Integer.MAX_VALUE}) {
            assertEquals(500, ShortcutOptions.holdMs(ShortcutOptions.HOLD_DOWN, milliseconds, 500));
            assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_UP, milliseconds, 500));
            assertEquals(1000, ShortcutOptions.holdMs(ShortcutOptions.TOGGLE_DOWN, milliseconds, 500));
        }
    }

    @Test public void modeDurationsHaveIndependentStablePreferenceKeys() {
        assertEquals("shortcut_hold_down_ms", ShortcutOptions.durationKey(0));
        assertEquals("shortcut_toggle_up_ms", ShortcutOptions.durationKey(1));
        assertEquals("shortcut_toggle_down_ms", ShortcutOptions.durationKey(2));
        java.util.Map<String, Integer> preferences = new java.util.HashMap<>();
        preferences.put(ShortcutOptions.durationKey(0), 300);
        preferences.put(ShortcutOptions.durationKey(1), 700);
        preferences.put(ShortcutOptions.durationKey(2), 1500);
        assertEquals(3, preferences.size());
        assertEquals(300, (int) preferences.get(ShortcutOptions.durationKey(0)));
        assertEquals(700, (int) preferences.get(ShortcutOptions.durationKey(1)));
        assertEquals(1500, (int) preferences.get(ShortcutOptions.durationKey(2)));
    }

}
