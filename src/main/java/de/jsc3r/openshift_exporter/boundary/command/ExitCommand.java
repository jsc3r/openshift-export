package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

public final class ExitCommand implements ShellCommand {
    @Override
    public String name() {
        return "exit";
    }

    @Override
    public List<String> aliases() {
        return List.of("quit");
    }

    @Override
    public String description() {
        return "Exits the shell without logging out.";
    }

    @Override
    public Result execute(List<String> args) {
        return args.isEmpty() ? Result.EXIT : Result.USAGE;
    }
}
