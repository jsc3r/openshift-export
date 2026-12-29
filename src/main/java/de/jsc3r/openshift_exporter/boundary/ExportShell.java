package de.jsc3r.openshift_exporter.boundary;

import de.jsc3r.openshift_exporter.boundary.command.*;

import java.io.*;
import java.util.*;
import java.util.function.ToIntFunction;

final class ExportShell {
    @FunctionalInterface
    interface Input {
        String read(String prompt) throws IOException;
    }

    @FunctionalInterface
    interface Oc {
        int run(List<String> command) throws IOException, InterruptedException;
    }

    private final Input input;
    private final PrintWriter output;
    private final CommandRegistry registry;

    ExportShell(
            Input input,
            PrintWriter output,
            Oc oc,
            LoginCommand.ActiveServer activeServer,
            ToIntFunction<String[]> export) {
        this.input = input;
        this.output = output;
        OcExecutor executor =
                command -> {
                    try {
                        return oc.run(command) == 0;
                    } catch (IOException e) {
                        output.println(
                                "oc konnte nicht gestartet werden. Prüfe die Installation und den"
                                    + " PATH.");
                        return false;
                    }
                };
        registry =
                new CommandRegistry(
                        output,
                        new LoginCommand(executor, activeServer, output),
                        new LogoutCommand(executor, output),
                        new WhoAmICommand(executor),
                        new ProjectsCommand(executor),
                        new ProjectCommand(executor),
                        new ContextsCommand(executor),
                        new ExportCommand(export, output),
                        new DiffCommand(args -> DiffApplication.execute(output, args)),
                        new ExitCommand());
    }

    static int start() {
        var out = new PrintWriter(System.out, true);
        return new ExportShell(
                        IO::readln,
                        out,
                        ExportShell::runOc,
                        ExportShell::currentServer,
                        args ->
                                ExportApplication.commandLine()
                                        .setCommandName("export")
                                        .execute(args))
                .runSession();
    }

    int runSession() {
        try {
            run();
            return 0;
        } catch (IOException | IOError e) {
            output.println("Eingabe konnte nicht gelesen werden.");
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 130;
        }
    }

    // Browser-Login und logout erben das Terminal, ohne Token in der Shell zu speichern.
    private static int runOc(List<String> args) throws IOException, InterruptedException {
        var process = new ProcessBuilder(args).inheritIO().start();
        try {
            return process.waitFor();
        } finally {
            process.destroy();
        }
    }

    private static String currentServer() throws Exception {
        byte[] response =
                Commands.run(
                        List.of(
                                "oc",
                                "config",
                                "view",
                                "--minify",
                                "-o",
                                "jsonpath={.clusters[0].cluster.server}"),
                        "Aktiven API-Server ermitteln");
        return new String(response, java.nio.charset.StandardCharsets.UTF_8).strip();
    }

    void run() throws IOException, InterruptedException {
        output.println("OpenShift-Exporter | help für Befehle, exit zum Beenden");
        output.println("Anmelden mit login [URL] oder direkt export -p PROJEKT ausführen.");
        while (true) {
            String line = input.read("oc-export> ");
            if (line == null || registry.execute(line) == ShellCommand.Result.EXIT) return;
        }
    }
}
