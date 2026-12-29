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
        return "Browser-Anmeldung an der HTTPS-API. Ohne URL gilt der aktive Kontext.";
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
                    "Kein API-Server im aktiven Kontext gefunden. Nutze login"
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
                    "Bitte die HTTPS-Adresse der OpenShift-API angeben, z. B."
                        + " https://api.example.org:6443");
            return Result.CONTINUE;
        }
        output.println("Öffne den folgenden Link im Browser auf diesem Rechner.");
        output.println("Die Shell wartet, bis die Anmeldung abgeschlossen ist.");
        if (oc.invoke(List.of("oc", "login", "--web", server, "--auto-open-browser=false")))
            output.println("Anmeldung erfolgreich. Projekte mit projects anzeigen.");
        else
            output.println(
                    "Anmeldung fehlgeschlagen. Prüfe vor dem Export den aktiven Kontext mit"
                        + " contexts.");
        return Result.CONTINUE;
    }
}
