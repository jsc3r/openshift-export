package de.jsc3r.openshift_exporter.boundary;

import de.jsc3r.openshift_exporter.control.ManifestExporter;
import de.jsc3r.openshift_exporter.entity.Resource;

import java.nio.file.*;
import java.util.*;

final class ExportDirectory {

    @FunctionalInterface
    interface Source {
        List<Resource> load() throws Exception;
    }

    @FunctionalInterface
    interface Kustomize {
        byte[] build(Path manifest) throws Exception;
    }

    private final String project;
    private final Kustomize kustomize;

    ExportDirectory(String project) {
        this(project, Documents::build);
    }

    ExportDirectory(String project, Kustomize kustomize) {
        this.project = project;
        this.kustomize = kustomize;
    }

    void export(Path directory, Source source) throws Exception {
        Path output = directory.resolve("export");
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("Target already exists: " + output);
        var plan = new ManifestExporter(project, System.err::println).plan(source.load());
        Path tmp = Files.createTempDirectory(directory, ".oc-export-");
        try {
            for (var file : plan.files().entrySet()) {
                Documents.write(tmp.resolve(file.getKey()), file.getValue());
            }
            System.out.println("Verifying Kustomize build …");
            Documents.verify(kustomize.build(tmp.resolve("manifest")), project, plan.expected());
            Files.move(tmp, output);
            System.out.println(
                    plan.expected().size()
                            + " resource(s) verified and exported to "
                            + output.resolve("manifest"));
        } finally {
            if (Files.exists(tmp)) {
                try (var paths = Files.walk(tmp)) {
                    for (var path : paths.sorted(Comparator.reverseOrder()).toList())
                        Files.delete(path);
                }
            }
        }
    }
}
