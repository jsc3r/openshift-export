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
        return "diff [-c KONTEXT] [-p PROJEKT]";
    }

    @Override
    public String example() {
        return "diff -c mein-kontext";
    }

    @Override
    public String description() {
        return "Vergleicht ./export/manifest per oc get mit dem Cluster.";
    }

    @Override
    public void help(PrintWriter out) {
        ShellCommand.super.help(out);
        out.println("  -c, --context   Kontext für den Vergleich (Standard: aktiver Kontext)");
        out.println("  -p, --project   Erwartetes Projekt. Muss zum Export passen.");
        out.println("Zeigt Feldpfade ohne Werte. Fehlende Leserechte werden separat gemeldet.");
    }

    @Override
    public Result execute(List<String> args) {
        compare.applyAsInt(args.toArray(String[]::new));
        return Result.CONTINUE;
    }
}
