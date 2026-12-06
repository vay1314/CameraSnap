package io.github.vay1314.camerasnap;

import java.util.function.BooleanSupplier;

final class PressGesture {
    interface Scheduler {
        void schedule(Runnable task, long delayMs);
        void cancel(Runnable task);
    }
    interface Actions { void start(); void stop(); }
    private final Scheduler scheduler;
    private final Actions actions;
    private final BooleanSupplier held;
    private boolean pressed, started, toggle;
    private final Runnable trigger;

    PressGesture(Scheduler scheduler, Actions actions) {
        this(scheduler, actions, () -> true);
    }

    PressGesture(Scheduler scheduler, Actions actions, BooleanSupplier held) {
        this.held = held;
        this.scheduler = scheduler;
        this.actions = actions;
        trigger = () -> {
            if (!pressed || !held.getAsBoolean()) return;
            if (toggle && started) {
                started = false;
                actions.stop();
            } else if (!started) {
                started = true;
                actions.start();
            }
        };
    }

    void down(long delayMs) {
        if (pressed) return;
        pressed = true;
        scheduler.schedule(trigger, Math.max(0, delayMs));
    }

    void setToggle(boolean value) {
        if (toggle != value) cancel();
        toggle = value;
    }

    void release() {
        scheduler.cancel(trigger);
        pressed = false;
        if (!toggle) cancel();
    }

    void cancel() {
        scheduler.cancel(trigger);
        pressed = false;
        if (started) {
            started = false;
            actions.stop();
        }
    }
}
