package com.mrlacar.terrains.tools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Output folders of the tools: {@code <game or server folder>/terrains/<date-time>-<name>/}. */
final class ToolOutput {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    private ToolOutput() {
    }

    static Path newFolder(Path base, String name) {
        Path root = base.resolve("terrains");
        String stem = LocalDateTime.now().format(STAMP) + "-" + name.replaceAll("[^A-Za-z0-9_.-]", "_");
        Path folder = root.resolve(stem);
        for (int i = 2; Files.exists(folder); i++) {
            folder = root.resolve(stem + "-" + i);
        }
        return folder.toAbsolutePath().normalize();
    }
}
