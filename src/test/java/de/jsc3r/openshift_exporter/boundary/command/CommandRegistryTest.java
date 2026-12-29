package de.jsc3r.openshift_exporter.boundary.command;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

class CommandRegistryTest {
    private final StringWriter text = new StringWriter();
    private final PrintWriter output = new PrintWriter(text, true);

    @Test
    void newCommandsProvideTheirOwnHelpAndAliases() throws Exception {
        var received = new ArrayList<String>();
        var custom =
                new ShellCommand() {
                    public String name() {
                        return "sample";
                    }

                    public List<String> aliases() {
                        return List.of("s");
                    }

                    public String description() {
                        return "An example command";
                    }

                    public Result execute(List<String> args) {
                        received.addAll(args);
                        return Result.CONTINUE;
                    }
                };
        var registry = new CommandRegistry(output, custom);
        registry.execute("help");
        assertTrue(text.toString().contains(custom.description()));
        registry.execute("s --help");
        assertTrue(text.toString().contains("Aufruf: sample"));
        assertTrue(received.isEmpty());
        registry.execute(" s   one  two ");
        assertEquals(List.of("one", "two"), received);
    }

    @Test
    void rejectsDuplicateNames() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandRegistry(output, new ExitCommand(), new ExitCommand()));
    }

    @Test
    void exitAndQuitOnlyEndTheShellWithoutArguments() throws Exception {
        var registry = new CommandRegistry(output, new ExitCommand());
        assertEquals(ShellCommand.Result.CONTINUE, registry.execute("quit --help"));
        assertEquals(ShellCommand.Result.CONTINUE, registry.execute("exit extra"));
        assertEquals(ShellCommand.Result.EXIT, registry.execute("quit"));
        assertEquals(ShellCommand.Result.EXIT, registry.execute("exit"));
    }

    @Test
    void projectAndProjectsUseDifferentOcCommands() throws Exception {
        var calls = new ArrayList<List<String>>();
        var registry =
                new CommandRegistry(
                        output, new ProjectCommand(calls::add), new ProjectsCommand(calls::add));
        registry.execute("project");
        registry.execute("projects");
        registry.execute("project other");
        registry.execute("projects --help");
        assertEquals(List.of(List.of("oc", "project"), List.of("oc", "projects")), calls);
    }
}
