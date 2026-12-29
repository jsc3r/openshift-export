package de.jsc3r.openshift_exporter.boundary.command;

import static de.jsc3r.openshift_exporter.boundary.command.ShellCommand.Result;

import java.io.PrintWriter;
import java.util.*;

public final class CommandRegistry {
    private final Map<String, ShellCommand> commands = new LinkedHashMap<>();
    private final PrintWriter output;

    public CommandRegistry(PrintWriter output, ShellCommand... entries) {
        this.output = output;
        for (var entry : entries) register(entry);
        register(new HelpCommand(this, output));
    }

    private void register(ShellCommand command) {
        bind(command.name(), command);
        command.aliases().forEach(alias -> bind(alias, command));
    }

    private void bind(String name, ShellCommand command) {
        if (commands.putIfAbsent(name, command) != null)
            throw new IllegalArgumentException("Befehlsname bereits vergeben: " + name);
    }

    List<ShellCommand> entries() {
        return commands.values().stream().distinct().toList();
    }

    void help(String name) {
        var command = commands.get(name);
        if (command == null)
            output.println("Unbekannter Befehl. Mit help zeigst du die Befehle an.");
        else command.help(output);
    }

    public Result execute(String line) throws InterruptedException {
        if (line.isBlank()) return Result.CONTINUE;
        var tokens = List.of(line.strip().split("\\s+"));
        String name = tokens.getFirst();
        var command = commands.get(name);
        var args = tokens.subList(1, tokens.size());
        if (command == null || args.contains("--help") || args.contains("-h")) {
            help(name);
            return Result.CONTINUE;
        }
        var result = command.execute(args);
        if (result != Result.USAGE) return result;
        command.help(output);
        return Result.CONTINUE;
    }
}
