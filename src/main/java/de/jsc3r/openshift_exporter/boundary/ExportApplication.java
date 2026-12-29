package de.jsc3r.openshift_exporter.boundary;

import picocli.CommandLine;
import picocli.CommandLine.*;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.Callable;

@Command(
        name = "oc-export",
        description =
                "Start the shell without arguments. Use -p to export directly to ./export."
                        + " Comparison: diff --help")
public final class ExportApplication implements Callable<Integer> {

    @Option(
            names = {"-p", "--project"},
            required = true,
            paramLabel = "PROJECT",
            description = "OpenShift project")
    String project;

    @Option(
            names = {"-c", "--context"},
            paramLabel = "CONTEXT",
            description = "Context for the export (default: active context)")
    String context;

    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Show help")
    boolean help;

    public static void main(String[] args) {
        launch(args, System::exit);
    }

    static void launch(String[] args, java.util.function.IntConsumer onFailure) {
        int status = run(args);
        if (status != 0) onFailure.accept(status);
    }

    private static int run(String[] args) {
        if (args.length == 0) return ExportShell.start();
        if (args[0].equals("diff"))
            return DiffApplication.execute(
                    new PrintWriter(System.out, true), Arrays.copyOfRange(args, 1, args.length));
        return commandLine().execute(args);
    }

    static CommandLine commandLine() {
        return new CommandLine(new ExportApplication())
                .setExecutionExceptionHandler(CliSupport.errorHandler("Export", 1));
    }

    @Override
    public Integer call() throws Exception {
        if (!CliSupport.validProject(project) || context != null && context.isBlank())
            throw new IllegalStateException("Invalid project or context.");
        Path cwd = Path.of("").toAbsolutePath();
        var client = new OpenShiftClient(project, context);
        var exporter = new ExportDirectory(project);
        exporter.export(cwd, client::read);
        return 0;
    }
}
