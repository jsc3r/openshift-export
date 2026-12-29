package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

public record ProjectCommand(OcExecutor oc) implements ShellCommand {
    @Override
    public String name() {
        return "project";
    }

    @Override
    public String description() {
        return "Zeigt das aktuelle Projekt.";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (!args.isEmpty()) return Result.USAGE;
        oc.invoke(List.of("oc", "project"));
        return Result.CONTINUE;
    }
}
