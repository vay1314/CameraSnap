package io.github.vay1314.camerasnap;

import java.util.ArrayDeque;

final class DiagnosticBuffer {
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private final int capacity;
    private int dropped;

    DiagnosticBuffer(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        this.capacity = capacity;
    }

    synchronized void add(String line) {
        if (lines.size() == capacity) { lines.removeFirst(); dropped++; }
        lines.addLast(line);
    }

    synchronized String drain() {
        String result = (dropped == 0 ? "" : "Older policy events discarded=" + dropped + "\n") + String.join("\n", lines);
        clear();
        return result;
    }

    synchronized void clear() { lines.clear(); dropped = 0; }
}
