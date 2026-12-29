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

@Command(name = "diff", description = "Compares ./export/manifest with the cluster using oc get.")
final class DiffApplication implements Callable<Integer> {
    @Option(
            names = {"-p", "--project"},
            description = "Expected project of the export")
    String project;

    @Option(
            names = {"-c", "--context"},
            description = "Alternative OpenShift context")
    String context;

    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Show help")
    boolean help;

    static int execute(PrintWriter output, String[] args) {
        return new CommandLine(new DiffApplication(output))
                .setOut(output)
                .setExecutionExceptionHandler(CliSupport.errorHandler("Comparison", 2))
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
            throw new IllegalStateException("No export found at ./export/manifest.");
        var local = readBuild(root, project);
        if (context != null && context.isBlank())
            throw new IllegalStateException("Empty context.");
        String namespace = local.values().iterator().next().meta().get("namespace").asText();
        for (var r : local.values()) ((ObjectNode) r.meta()).remove("namespace");
        output.println(
                "Project " + namespace + " | Context " + (context == null ? "(active)" : context));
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
                    throw new IllegalStateException("No valid project for " + item.id());
                if (project == null) project = ns;
                if (!project.equals(ns))
                    throw new IllegalStateException("Project does not match the export.");
                if (local.putIfAbsent(item.id(), item) != null)
                    throw new IllegalStateException("Duplicate resource: " + item.id());
            }
        }
        if (local.isEmpty()) throw new IllegalStateException("Empty Kustomize build.");
        return local;
    }

    void print(DiffReport report) {
        report.changed()
                .forEach(
                        (id, paths) -> {
                            output.println("CHANGED  " + id);
                            paths.forEach(path -> output.println("  " + path));
                        });
        report.missing().forEach(id -> output.println("MISSING IN CLUSTER  " + id));
        report.additional().forEach(id -> output.println("ONLY IN CLUSTER  " + id));
        report.unreadable().forEach(id -> output.println("NOT CHECKED  " + id));
        output.printf(
                "Equal: %d | Changed: %d | Missing: %d | Additional: %d | Not checked: %d%n",
                report.equal(),
                report.changed().size(),
                report.missing().size(),
                report.additional().size(),
                report.unreadable().size());
        if (report.exitCode() == 2)
            output.println("Comparison incomplete. Check read permissions and connectivity.");
    }
}
