package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.util.List;

record HelpCommand(CommandRegistry registry, PrintWriter output) implements ShellCommand {
    @Override
    public String name() {
        return "help";
    }

    @Override
    public List<String> aliases() {
        return List.of("-h", "--help");
    }

    @Override
    public String usage() {
        return "help [COMMAND]";
    }

    @Override
    public String description() {
        return "Lists all commands or shows help for a specific command.";
    }

    @Override
    public String example() {
        return "help login";
    }

    @Override
    public Result execute(List<String> args) {
        if (args.size() > 1) return Result.USAGE;
        if (args.isEmpty()) {
            for (var command : registry.entries())
                output.printf("%-32s %s%n", command.usage(), command.description());
            output.println("Details: help COMMAND or COMMAND --help");
        } else {
            registry.help(args.getFirst());
        }
        return Result.CONTINUE;
    }
}
