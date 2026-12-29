package de.jsc3r.openshift_exporter.boundary;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

class WorkflowIT {
    @TempDir Path work;
    private static final Path JAR =
            Path.of(System.getProperty("exportJar", "target/oc-export.jar")).toAbsolutePath();

    @BeforeEach
    void installMock() throws Exception {
        Path mock = Files.copy(Path.of("src/test/resources/mock-oc"), work.resolve("oc"));
        assertTrue(mock.toFile().setExecutable(true));
    }

    // The packaged JAR runs in a separate process. The same coverage measurement includes this code.
    private String run(int status, String input, String... args) throws Exception {
        var cmd = new ArrayList<String>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(arg -> arg.startsWith("-javaagent:") && arg.contains("jacoco"))
                .forEach(cmd::add);
        cmd.addAll(List.of("-jar", JAR.toString()));
        cmd.addAll(List.of(args));
        var log = work.resolve("output.txt");
        var builder =
                new ProcessBuilder(cmd)
                        .directory(work.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile());
        builder.environment()
                .put("PATH", work + java.io.File.pathSeparator + System.getenv("PATH"));
        builder.environment().put("KUBECONFIG", work.resolve("isolated-config").toString());
        var process = builder.start();
        try {
            try (var writer = process.outputWriter()) {
                writer.write(input);
            }
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            var output = Files.readString(log);
            assertEquals(status, process.exitValue(), output);
            return output;
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void loginExportDiffAndLogout() throws Exception {
        var output = run(0, "login\nexport -p demo\ndiff\nlogout\nexit\n");
        assertTrue(output.contains("Mock-Login"), output);
        assertTrue(output.contains("Equal: 1"), output);
        assertTrue(output.contains("Mock-Logout"), output);
        assertTrue(Files.exists(work.resolve("export/manifest/_shared/configmap.yaml")));
        assertFalse(Files.readString(work.resolve("calls.log")).contains("apply"));
    }

    @Test
    void directCallsReportChangesAndIncompleteReads() throws Exception {
        assertTrue(run(0, "", "-p", "demo", "-c", "dev").contains("1 resource(s)"));
        Files.createFile(work.resolve("changed"));
        assertTrue(run(1, "", "diff", "--context", "dev").contains("/data/setting"));
        Files.createFile(work.resolve("denied"));
        assertTrue(run(2, "", "diff").contains("NOT CHECKED"));
        assertTrue(run(2, "", "diff", "-c", " ").contains("Empty context"));
    }

    @Test
    void invalidResponsesAndAbsentExport() throws Exception {
        assertTrue(run(2, "", "diff").contains("No export"));
        Files.createFile(work.resolve("invalid-json"));
        assertTrue(run(1, "", "-p", "demo").contains("Export failed"));
        assertFalse(Files.exists(work.resolve("export")));
        Files.delete(work.resolve("invalid-json"));
        run(0, "", "-p", "demo");
        Files.createFile(work.resolve("invalid-json"));
        assertTrue(run(2, "", "diff").contains("Comparison failed"));
    }
}
