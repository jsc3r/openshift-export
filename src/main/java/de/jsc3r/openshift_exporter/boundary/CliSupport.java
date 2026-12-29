package de.jsc3r.openshift_exporter.boundary;

import picocli.CommandLine;

import java.util.regex.Pattern;

final class CliSupport {
    private static final Pattern PROJECT = Pattern.compile("[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?");

    private CliSupport() {}

    static boolean validProject(String name) {
        return PROJECT.matcher(name).matches();
    }

    static CommandLine.IExecutionExceptionHandler errorHandler(String operation, int exitCode) {
        return (error, command, _) -> {
            // Parserfehler können Inhalte aus Secrets enthalten.
            String message =
                    error instanceof IllegalStateException
                            ? error.getMessage()
                            : operation
                                    + " fehlgeschlagen ("
                                    + error.getClass().getSimpleName()
                                    + ").";
            command.getErr().println("Fehler: " + message);
            return exitCode;
        };
    }
}
