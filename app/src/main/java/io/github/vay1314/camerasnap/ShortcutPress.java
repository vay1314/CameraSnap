package io.github.vay1314.camerasnap;

final class ShortcutPress {
    static final long CONFIG_WAIT_MS = 5000;
    static final class Press {
        final int key;
        final long downTime, elapsedTime;
        boolean claimed, waiting, canceled, dispatched;
        Press(int key, long downTime, boolean claimed, boolean waiting, long elapsedTime) {
            this.key = key;
            this.downTime = downTime;
            this.elapsedTime = elapsedTime;
            this.claimed = claimed;
            this.waiting = waiting;
            this.dispatched = !waiting;
        }
    }
    private Press pressed;

    synchronized Press down(int key, long downTime, boolean claimed, boolean waiting) {
        return down(key, downTime, claimed, waiting, 0);
    }

    synchronized Press down(int key, long downTime, boolean claimed, boolean waiting, long elapsedTime) {
        pressed = new Press(key, downTime, claimed, waiting, elapsedTime);
        return pressed;
    }

    synchronized Press release(int key, long downTime) {
        if (pressed == null || pressed.key != key || pressed.downTime != downTime) return null;
        Press result = pressed;
        pressed = null;
        return result;
    }

    synchronized boolean isClaimed(int key, long downTime) {
        return pressed != null && pressed.key == key && pressed.downTime == downTime && pressed.claimed;
    }

    synchronized boolean isHeld(Press press) { return press != null && pressed == press && !press.canceled; }

    synchronized boolean isWaiting(long now) {
        if (pressed != null && pressed.waiting && now - pressed.downTime >= CONFIG_WAIT_MS) discardWaiting();
        return pressed != null && pressed.waiting;
    }

    synchronized Press resumeWaiting(int selectedKey, long now) {
        if (!isWaiting(now) || pressed.key != selectedKey) return null;
        pressed.waiting = false;
        pressed.dispatched = true;
        return pressed;
    }

    synchronized boolean hasOtherKey(int key) { return pressed != null && pressed.key != key; }

    synchronized void cancelDispatched() {
        if (pressed != null && !pressed.waiting) pressed.canceled = true;
    }

    synchronized void cancel() {
        if (pressed == null) return;
        pressed.waiting = false;
        pressed.canceled = true;
        if (!pressed.claimed) pressed = null;
    }

    synchronized void discardWaiting() {
        if (pressed == null || !pressed.waiting) return;
        if (pressed.claimed) { pressed.waiting = false; pressed.canceled = true; }
        else pressed = null;
    }
}
