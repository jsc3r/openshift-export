package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

public record ProjectsCommand(OcExecutor oc) implements ShellCommand {
    @Override
    public String name() {
        return "projects";
    }

    @Override
    public String description() {
        return "Listet die verfügbaren OpenShift-Projekte auf.";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (!args.isEmpty()) return Result.USAGE;
        oc.invoke(List.of("oc", "projects"));
        return Result.CONTINUE;
    }
}
