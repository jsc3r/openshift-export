package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.net.URI;
import java.util.List;
import java.util.Set;

public record LoginCommand(OcExecutor oc, ActiveServer activeServer, PrintWriter output)
        implements ShellCommand {
    @FunctionalInterface
    public interface ActiveServer {
        String read() throws Exception;
    }

    @Override
    public String name() {
        return "login";
    }

    @Override
    public String usage() {
        return "login [URL]";
    }

    @Override
    public String description() {
        return "Browser login to the HTTPS API. Without a URL, the active context is used.";
    }

    @Override
    public String example() {
        return "login https://api.example.org:6443";
    }

    @Override
    public Result execute(List<String> args) throws InterruptedException {
        if (args.size() > 1) return Result.USAGE;
        String server;
        try {
            server = args.isEmpty() ? activeServer.read() : args.getFirst();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            server = "";
        }
        if (server.isBlank()) {
            output.println(
                    "No API server found in the active context. Use login"
                        + " https://api.example.org:6443");
            return Result.CONTINUE;
        }
        try {
            var uri = URI.create(server.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || !Set.of("", "/").contains(uri.getPath())
                    || uri.getPort() == 0
                    || uri.getPort() > 65535) throw new IllegalArgumentException();
            server = uri.toASCIIString().replaceFirst("/$", "");
        } catch (IllegalArgumentException e) {
            output.println(
                    "Specify the HTTPS address of the OpenShift API, for example:"
                        + " https://api.example.org:6443");
            return Result.CONTINUE;
        }
        output.println("Open the following link in a browser on this computer.");
        output.println("The shell waits for the login to complete.");
        if (oc.invoke(List.of("oc", "login", "--web", server, "--auto-open-browser=false")))
            output.println("Login successful. Use projects to list projects.");
        else
            output.println(
                    "Login failed. Before exporting, check the active context with"
                        + " contexts.");
        return Result.CONTINUE;
    }
}
