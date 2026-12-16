package io.github.vay1314.camerasnap;

import java.util.function.BooleanSupplier;

final class ShortcutScope {
    static final String SCREEN_OFF_KEY = "shortcut_screen_off";
    static final String SCREEN_ON_KEY = "shortcut_screen_on";
    static final ShortcutScope DEFAULT = new ShortcutScope(true, true);
    final boolean screenOff, screenOn;

    ShortcutScope(boolean screenOff, boolean screenOn) {
        this.screenOff = screenOff;
        this.screenOn = screenOn;
    }

    boolean allowsControl(boolean captureActive, BooleanSupplier interactive) {
        return captureActive || allows(interactive);
    }

    boolean allows(BooleanSupplier interactive) {
        if (screenOff == screenOn) return screenOff;
        return interactive.getAsBoolean() ? screenOn : screenOff;
    }
}
