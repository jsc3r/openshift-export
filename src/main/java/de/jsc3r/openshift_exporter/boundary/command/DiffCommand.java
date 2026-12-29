package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.util.List;
import java.util.function.ToIntFunction;

public record DiffCommand(ToIntFunction<String[]> compare) implements ShellCommand {
    @Override
    public String name() {
        return "diff";
    }

    @Override
    public String usage() {
        return "diff [-c CONTEXT] [-p PROJECT]";
    }

    @Override
    public String example() {
        return "diff -c my-context";
    }

    @Override
    public String description() {
        return "Compares ./export/manifest with the cluster using oc get.";
    }

    @Override
    public void help(PrintWriter out) {
        ShellCommand.super.help(out);
        out.println("  -c, --context   Context for the comparison (default: active context)");
        out.println("  -p, --project   Expected project. Must match the export.");
        out.println("Shows field paths without values. Missing read permissions are reported separately.");
    }

    @Override
    public Result execute(List<String> args) {
        compare.applyAsInt(args.toArray(String[]::new));
        return Result.CONTINUE;
    }
}
