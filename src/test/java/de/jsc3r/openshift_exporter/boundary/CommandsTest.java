package de.jsc3r.openshift_exporter.boundary;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

class CommandsTest {
    @Test
    void reportsMissingExecutable(@TempDir Path dir) {
        var command = List.of(dir.resolve("missing").toString());
        var error = assertThrows(IllegalStateException.class, () -> Commands.run(command, "test"));
        assertInstanceOf(java.io.IOException.class, error.getCause());
    }

    @Test
    void terminatesProcessWhenDeadlineExpires() {
        var error =
                assertThrows(
                        IllegalStateException.class,
                        () -> Commands.run(List.of("/bin/sleep", "10"), "test", Duration.ZERO));
        assertEquals("Zeitüberschreitung bei test", error.getMessage());
    }
}
