package de.jsc3r.openshift_exporter.boundary;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;

class PackagedJarIT {
    @Test
    void startsCurrentEntryPointWithoutClusterAccess() throws Exception {
        Path jar =
                Path.of(System.getProperty("exportJar", "target/oc-export.jar")).toAbsolutePath();
        try (JarFile file = new JarFile(jar.toFile())) {
            assertEquals(
                    ExportApplication.class.getName(),
                    file.getManifest().getMainAttributes().getValue("Main-Class"));
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String help =
                new String(
                        Commands.run(List.of(java, "-jar", jar.toString(), "--help"), "JAR launch"));
        assertTrue(help.contains("--project"));
        assertTrue(help.contains("--context"));
    }
}
