package io.github.vay1314.camerasnap;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

final class DiagnosticStore {
    private final File current, previous;
    private final long limit;

    DiagnosticStore(File directory, long limit) throws IOException {
        if (limit < 1) throw new IllegalArgumentException("limit");
        Files.createDirectories(directory.toPath());
        current = new File(directory, "current.txt");
        previous = new File(directory, "previous.txt");
        this.limit = limit;
    }

    synchronized void append(String text) throws IOException {
        byte[] bytes = (text + "\n").getBytes(StandardCharsets.UTF_8);
        if (bytes.length > limit) {
            byte[] omitted = "[oversized diagnostic entry omitted]\n".getBytes(StandardCharsets.UTF_8);
            bytes = java.util.Arrays.copyOf(omitted, (int) Math.min(limit, omitted.length));
        }
        if (current.length() + bytes.length > limit) {
            Files.deleteIfExists(previous.toPath());
            if (current.exists()) Files.move(current.toPath(), previous.toPath());
        }
        Files.write(current.toPath(), bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    synchronized String read() throws IOException { return read(previous) + read(current); }

    private static String read(File file) throws IOException {
        return file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
    }

    synchronized void clear() throws IOException {
        Files.deleteIfExists(previous.toPath());
        Files.deleteIfExists(current.toPath());
    }
}
