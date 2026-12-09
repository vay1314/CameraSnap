package io.github.vay1314.camerasnap;

final class DiagnosticGate {
    private boolean enabled;
    private long generation;

    synchronized void setEnabled(boolean value) {
        if (enabled != value) { enabled = value; generation++; }
    }

    synchronized boolean isEnabled() { return enabled; }
    synchronized long token() { return enabled ? generation : -1; }
    synchronized boolean accepts(long token) { return enabled && token == generation; }
}
