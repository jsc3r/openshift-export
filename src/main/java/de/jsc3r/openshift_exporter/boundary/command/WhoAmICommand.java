package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

public record WhoAmICommand(OcExecutor oc) implements ShellCommand {
    @Override
    public String name() {
        return "whoami";
    }

    @Override
    public String usage() {
        return "whoami [--show-server]";
    }

    @Override
    public String description() {
        return "Zeigt den Benutzer oder mit --show-server die API-Adresse.";
    }

    @Override
    public String example() {
        return "whoami --show-server";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (args.isEmpty()) oc.invoke(List.of("oc", "whoami"));
        else if (args.equals(List.of("--show-server")))
            oc.invoke(List.of("oc", "whoami", "--show-server"));
        else return Result.USAGE;
        return Result.CONTINUE;
    }
}
