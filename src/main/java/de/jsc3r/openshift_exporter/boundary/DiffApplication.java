package de.jsc3r.openshift_exporter.boundary;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.control.ManifestDiff;
import de.jsc3r.openshift_exporter.entity.*;

import picocli.CommandLine;
import picocli.CommandLine.*;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;

@Command(name = "diff", description = "Vergleicht ./export/manifest mit dem Cluster über oc get.")
final class DiffApplication implements Callable<Integer> {
    @Option(
            names = {"-p", "--project"},
            description = "Erwartetes Projekt des Exports")
    String project;

    @Option(
            names = {"-c", "--context"},
            description = "Alternativer OpenShift-Kontext")
    String context;

    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Hilfe anzeigen")
    boolean help;

    static int execute(PrintWriter output, String[] args) {
        return new CommandLine(new DiffApplication(output))
                .setOut(output)
                .setExecutionExceptionHandler(CliSupport.errorHandler("Vergleich", 2))
                .execute(args);
    }

    private final PrintWriter output;

    DiffApplication(PrintWriter output) {
        this.output = output;
    }

    @Override
    public Integer call() throws Exception {
        Path root = Path.of("export", "manifest");
        if (!Files.isDirectory(root))
            throw new IllegalStateException("Kein Export unter ./export/manifest gefunden.");
        var local = readBuild(root, project);
        if (context != null && context.isBlank())
            throw new IllegalStateException("Leerer Kontext.");
        String namespace = local.values().iterator().next().meta().get("namespace").asText();
        for (var r : local.values()) ((ObjectNode) r.meta()).remove("namespace");
        output.println(
                "Projekt " + namespace + " | Kontext " + (context == null ? "(aktiv)" : context));
        var client = new OpenShiftClient(namespace, context);
        var snapshot = new ClusterReader(client, namespace).read(local);
        var report = new ManifestDiff().compare(local, snapshot);
        print(report);
        return report.exitCode();
    }

    static Map<String, Resource> readBuild(Path root, String project) throws Exception {
        return parseBuild(Documents.build(root), project);
    }

    static Map<String, Resource> parseBuild(byte[] build, String project) throws Exception {
        var local = new TreeMap<String, Resource>();
        try (MappingIterator<ObjectNode> docs =
                Documents.YAML.readerFor(ObjectNode.class).readValues(build)) {
            while (docs.hasNextValue()) {
                var item = new Resource(docs.nextValue());
                String ns = item.meta().path("namespace").asText("");
                if (!CliSupport.validProject(ns))
                    throw new IllegalStateException("Kein gültiges Projekt für " + item.id());
                if (project == null) project = ns;
                if (!project.equals(ns))
                    throw new IllegalStateException("Projekt stimmt nicht mit dem Export überein.");
                if (local.putIfAbsent(item.id(), item) != null)
                    throw new IllegalStateException("Doppelte Ressource: " + item.id());
            }
        }
        if (local.isEmpty()) throw new IllegalStateException("Leerer Kustomize-Build.");
        return local;
    }

    void print(DiffReport report) {
        report.changed()
                .forEach(
                        (id, paths) -> {
                            output.println("GEÄNDERT  " + id);
                            paths.forEach(path -> output.println("  " + path));
                        });
        report.missing().forEach(id -> output.println("FEHLT IM CLUSTER  " + id));
        report.additional().forEach(id -> output.println("NUR IM CLUSTER  " + id));
        report.unreadable().forEach(id -> output.println("NICHT GEPRÜFT  " + id));
        output.printf(
                "Gleich: %d | Geändert: %d | Fehlt: %d | Zusätzlich: %d | Nicht geprüft: %d%n",
                report.equal(),
                report.changed().size(),
                report.missing().size(),
                report.additional().size(),
                report.unreadable().size());
        if (report.exitCode() == 2)
            output.println("Vergleich unvollständig. Leserechte und Verbindung prüfen.");
    }
}
