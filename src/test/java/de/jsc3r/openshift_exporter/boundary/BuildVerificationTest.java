package de.jsc3r.openshift_exporter.boundary;

import static de.jsc3r.openshift_exporter.Fixtures.resource;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

class BuildVerificationTest {
    @TempDir Path directory;

    @Test
    void verificationRequiresMatchingNamespaceAndAllExpectedResources() throws Exception {
        var config = resource("ConfigMap", "settings", "{}");
        var expected = Map.of(config.id(), config.body());
        Documents.write(directory.resolve("cm.yaml"), List.of(config.body()));
        Path build = directory.resolve("kustomization.yaml");
        for (String namespace : List.of("", "namespace: other")) {
            Files.writeString(build, "resources: [cm.yaml]\n" + namespace + "\n");
            var error =
                    assertThrows(
                            IllegalStateException.class,
                            () -> Documents.verify(Documents.build(directory), "demo", expected));
            assertTrue(error.getMessage().contains(config.id()));
        }
        Files.writeString(build, "resources: []\nnamespace: demo\n");
        var missing =
                assertThrows(
                        IllegalStateException.class,
                        () -> Documents.verify(Documents.build(directory), "demo", expected));
        assertEquals("Missing from build: " + config.id(), missing.getMessage());
    }

    @Test
    void failedBuildLeavesNoPartialExportOrTemporaryFiles() throws Exception {
        var config = resource("ConfigMap", "settings", "{}");
        var failure = new IllegalStateException("Kustomize failed");
        var exporter =
                new ExportDirectory(
                        "demo",
                        manifest -> {
                            assertTrue(Files.isRegularFile(manifest.resolve("kustomization.yaml")));
                            throw failure;
                        });
        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> exporter.export(directory, () -> List.of(config))));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(), files.toList());
        }
    }
}
