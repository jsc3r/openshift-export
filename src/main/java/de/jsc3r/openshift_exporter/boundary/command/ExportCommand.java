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
        return "export -p PROJEKT [-c KONTEXT]";
    }

    @Override
    public String example() {
        return "export --project mein-projekt --context mein-kontext";
    }

    @Override
    public String description() {
        return "Exportiert und prüft Manifeste unter ./export/manifest. Ein bestehender Export"
                   + " bleibt erhalten.";
    }

    @Override
    public void help(PrintWriter out) {
        ShellCommand.super.help(out);
        out.println("  -p, --project   OpenShift-Projekt (erforderlich)");
        out.println("  -c, --context   Kontext für diesen Export (Standard: aktiver Kontext)");
    }

    @Override
    public Result execute(List<String> args) {
        if (export.applyAsInt(args.toArray(String[]::new)) != 0)
            output.println("Export nicht abgeschlossen. Hilfe: export --help");
        return Result.CONTINUE;
    }
}
