package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.util.List;
import java.util.function.ToIntFunction;

public record ExportCommand(ToIntFunction<String[]> export, PrintWriter output)
        implements ShellCommand {
    @Override
    public String name() {
        return "export";
    }

    @Override
    public String usage() {
        return "export -p PROJECT [-c CONTEXT]";
    }

    @Override
    public String example() {
        return "export --project my-project --context my-context";
    }

    @Override
    public String description() {
        return "Exports and verifies manifests under ./export/manifest. An existing export"
                   + " is preserved.";
    }

    @Override
    public void help(PrintWriter out) {
        ShellCommand.super.help(out);
        out.println("  -p, --project   OpenShift project (required)");
        out.println("  -c, --context   Context for this export (default: active context)");
    }

    @Override
    public Result execute(List<String> args) {
        if (export.applyAsInt(args.toArray(String[]::new)) != 0)
            output.println("Export not completed. Help: export --help");
        return Result.CONTINUE;
    }
}
