package com.lasttrainhome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ArchitectureTest {

    private static final Path SOURCES = Path.of("src", "main", "java", "com", "lasttrainhome");

    /** The routing engine must stay usable without the web application around it. */
    @ParameterizedTest
    @ValueSource(strings = {"transit", "routing", "planning"})
    void theEngineDoesNotUseFrameworksOrTheApplication(String packageName) throws IOException {
        try (Stream<Path> files = Files.list(SOURCES.resolve(packageName))) {
            List<Path> sources = files.toList();
            assertFalse(sources.isEmpty());
            for (Path source : sources) {
                List<String> imports = Files.readAllLines(source).stream().filter(line -> line.startsWith("import ")
                        && !line.matches("import (static )?(java\\.|org\\.apache\\.commons\\.csv\\.|com\\.lasttrainhome\\.(transit|routing|planning)\\.).*"))
                        .toList();
                assertEquals(List.of(), imports, source.toString());
            }
        }
    }
}
