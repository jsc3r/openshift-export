package de.jsc3r.openshift_exporter.boundary;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

final class Commands {

    private Commands() {}

    static byte[] run(List<String> args, String operation) throws Exception {
        return run(args, operation, Duration.ofMinutes(2));
    }

    static byte[] run(List<String> args, String operation, Duration timeout) throws Exception {
        Process process;
        try {
            process =
                    new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            throw new IllegalStateException(args.getFirst() + " could not be started.", e);
        }
        try {
            process.getOutputStream().close();
            var reader = new FutureTask<>(() -> process.getInputStream().readAllBytes());
            Thread.startVirtualThread(reader);
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS))
                throw new IllegalStateException("Timeout while running " + operation);
            if (process.exitValue() != 0)
                throw new IllegalStateException(
                        operation + " failed (exit code " + process.exitValue() + ").");
            return reader.get(10, TimeUnit.SECONDS);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
