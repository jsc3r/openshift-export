package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.util.List;

public record LogoutCommand(OcExecutor oc, PrintWriter output) implements ShellCommand {
    @Override
    public String name() {
        return "logout";
    }

    @Override
    public String description() {
        return "Meldet dich im aktiven OpenShift-Kontext ab. Die Shell bleibt geöffnet.";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (!args.isEmpty()) return Result.USAGE;
        if (oc.invoke(List.of("oc", "logout"))) output.println("Abmeldung erfolgreich.");
        else output.println("Abmeldung fehlgeschlagen. Prüfe den Anmeldestatus mit whoami.");
        return Result.CONTINUE;
    }
}
