package de.jsc3r.openshift_exporter.boundary;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

class ExportShellTest {
    private final List<List<String>> commands = new ArrayList<>();
    private final List<List<String>> exports = new ArrayList<>();
    private final StringWriter output = new StringWriter();

    private String server = "https://active.example.org:6443";

    private void run(int ocStatus, String... lines) throws Exception {
        var input = new ArrayDeque<>(List.of(lines));
        new ExportShell(
                        _ -> input.poll(),
                        new PrintWriter(output, true),
                        args -> {
                            commands.add(args);
                            return ocStatus;
                        },
                        () -> server,
                        args -> {
                            exports.add(List.of(args));
                            return 0;
                        })
                .run();
    }

    @Test
    void loginAndExport() throws Exception {
        run(
                0,
                "login https://api.example.org:6443/",
                "whoami",
                "projects",
                "export -p demo",
                "exit",
                "export -p another");
        assertEquals(
                List.of(
                        List.of(
                                "oc",
                                "login",
                                "--web",
                                "https://api.example.org:6443",
                                "--auto-open-browser=false"),
                        List.of("oc", "whoami"),
                        List.of("oc", "projects")),
                commands);
        assertEquals(List.of(List.of("-p", "demo")), exports);
        assertTrue(output.toString().contains("Anmeldung erfolgreich"));
    }

    @Test
    void supportsInlineServerAndContinuesAfterLoginFailure() throws Exception {
        run(1, "login https://api.example.org", "contexts", "help");
        assertEquals("https://api.example.org", commands.getFirst().get(3));
        assertEquals(List.of("oc", "config", "get-contexts"), commands.getLast());
        assertTrue(output.toString().contains("Anmeldung fehlgeschlagen"));
        assertTrue(output.toString().contains("export -p"));
    }

    @Test
    void onlySupportedCommandsAndHttpsServersAreAccepted() throws Exception {
        run(
                0,
                "oc delete project demo",
                "login http://example.org",
                "login https://user:pass@example.org",
                "login https://example.org?token=redacted",
                "login --web",
                "",
                "oc whoami --show-token");
        assertTrue(commands.isEmpty());
        assertFalse(output.toString().contains("redacted"));
        assertTrue(exports.isEmpty());
    }

    @Test
    void existingSessionNeedsNoLogin() throws Exception {
        run(0, "export --context dev --project demo", "export -p next");
        assertTrue(commands.isEmpty());
        assertEquals(
                List.of(List.of("--context", "dev", "--project", "demo"), List.of("-p", "next")),
                exports);
    }

    @Test
    void loginUsesCurrentContextWithoutPrompt() throws Exception {
        run(0, "login", "whoami --show-server");
        assertEquals(
                List.of("oc", "login", "--web", server, "--auto-open-browser=false"),
                commands.getFirst());
        assertEquals(List.of("oc", "whoami", "--show-server"), commands.getLast());
    }

    @Test
    void missingContextSuggestsExplicitServer() throws Exception {
        server = "";
        run(0, "login");
        assertTrue(commands.isEmpty());
        assertTrue(output.toString().contains("login https://"));
    }

    @Test
    void helpIsAvailableWithoutExecutingCommands() throws Exception {
        for (String command :
                List.of(
                        "login",
                        "logout",
                        "whoami",
                        "projects",
                        "project",
                        "contexts",
                        "export",
                        "diff",
                        "exit",
                        "help")) {
            for (String request :
                    List.of("help " + command, command + " --help", command + " -h")) {
                output.getBuffer().setLength(0);
                run(0, request);
                assertTrue(output.toString().contains("Aufruf: " + command), request);
            }
        }
        assertTrue(commands.isEmpty());
        assertTrue(exports.isEmpty());
    }

    @Test
    void logoutOnlyEndsTheOpenShiftSession() throws Exception {
        run(0, "logout", "whoami", "exit", "logout");
        assertEquals(List.of(List.of("oc", "logout"), List.of("oc", "whoami")), commands);
        assertTrue(output.toString().contains("Abmeldung erfolgreich"));
    }

    @Test
    void invalidLogoutArgumentsNeverEndTheSession() throws Exception {
        run(0, "logout --all", "exit");
        assertTrue(commands.isEmpty());
        assertTrue(output.toString().contains("Aufruf: logout"));
    }

    @Test
    void failedLogoutLeavesTheShellOpen() throws Exception {
        run(1, "logout", "help");
        assertEquals(List.of(List.of("oc", "logout")), commands);
        assertTrue(output.toString().contains("Abmeldung fehlgeschlagen"));
        assertTrue(output.toString().contains("help [BEFEHL]"));
    }

    @Test
    void unsupportedArgumentsNeverReachOc() throws Exception {
        run(
                0,
                "help a b",
                "whoami --bad",
                "projects other",
                "contexts other",
                "login a b",
                "login https:/missing",
                "login https://api.example.org#fragment",
                "login https://api.example.org/path",
                "login https://api.example.org:0",
                "login https://api.example.org:65536");
        assertTrue(commands.isEmpty());
        assertTrue(output.toString().contains("HTTPS-Adresse"));
    }

    @Test
    void shellRemainsUsableAfterCommandErrors() {
        var input = new ArrayDeque<>(List.of("login", "whoami", "export -p demo", "exit"));
        var shell =
                new ExportShell(
                        _ -> input.poll(),
                        new PrintWriter(output, true),
                        _ -> {
                            throw new java.io.IOException();
                        },
                        () -> {
                            throw new IllegalStateException();
                        },
                        _ -> 1);
        assertEquals(0, shell.runSession());
        assertTrue(output.toString().contains("Kein API-Server"));
        assertTrue(output.toString().contains("oc konnte nicht gestartet werden"));
        assertTrue(output.toString().contains("Export nicht abgeschlossen"));
    }

    @Test
    void readFailureEndsSession() {
        var shell =
                new ExportShell(
                        _ -> {
                            throw new java.io.IOException();
                        },
                        new PrintWriter(output, true),
                        _ -> 0,
                        () -> server,
                        _ -> 0);
        assertEquals(1, shell.runSession());
        assertTrue(output.toString().contains("Eingabe konnte nicht gelesen werden"));
    }

    @Test
    void interruptedLoginRestoresInterruptFlag() {
        var shell =
                new ExportShell(
                        _ -> "login",
                        new PrintWriter(output, true),
                        _ -> 0,
                        () -> {
                            throw new InterruptedException();
                        },
                        _ -> 0);
        try {
            assertEquals(130, shell.runSession());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void invalidProjectAndBlankContextSignalFailure() {
        var codes = new ArrayList<Integer>();
        ExportApplication.launch(new String[] {"-p", "invalid/name"}, codes::add);
        ExportApplication.launch(new String[] {"-p", "demo", "-c", " "}, codes::add);
        assertEquals(List.of(1, 1), codes);
    }
}
