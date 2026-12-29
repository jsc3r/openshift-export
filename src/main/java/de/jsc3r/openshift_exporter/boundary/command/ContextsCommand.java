package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

public record ContextsCommand(OcExecutor oc) implements ShellCommand {
    @Override
    public String name() {
        return "contexts";
    }

    @Override
    public String description() {
        return "Listet Kontexte auf und markiert den aktiven Kontext.";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (!args.isEmpty()) return Result.USAGE;
        oc.invoke(List.of("oc", "config", "get-contexts"));
        return Result.CONTINUE;
    }
}
