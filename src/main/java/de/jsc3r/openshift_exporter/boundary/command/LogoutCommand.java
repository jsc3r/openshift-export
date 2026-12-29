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
        return "Logs out of the active OpenShift context. The shell remains open.";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (!args.isEmpty()) return Result.USAGE;
        if (oc.invoke(List.of("oc", "logout"))) output.println("Logout successful.");
        else output.println("Logout failed. Check the login status with whoami.");
        return Result.CONTINUE;
    }
}
