package de.jsc3r.openshift_exporter.boundary;

import static de.jsc3r.openshift_exporter.Fixtures.resource;

import static org.junit.jupiter.api.Assertions.*;

import de.jsc3r.openshift_exporter.control.ManifestDiff;
import de.jsc3r.openshift_exporter.entity.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.*;
import java.util.*;

class DiffTest {
    private static Resource config(String name, String value) throws Exception {
        return resource("ConfigMap", name, "data: {PASSWORD: '" + value + "'}");
    }

    private static byte[] live(Resource... resources) throws Exception {
        var items = Documents.JSON.createArrayNode();
        for (var item : resources) {
            var doc = item.body().deepCopy();
            doc.withObject("/metadata").put("namespace", "demo").put("resourceVersion", "900");
            doc.putObject("status").put("state", "active");
            items.add(doc);
        }
        return Documents.JSON.writeValueAsBytes(Map.of("items", items));
    }

    private static DiffReport compare(OpenShiftClient.Runner runner, Resource... resources)
            throws Exception {
        var local = new TreeMap<String, Resource>();
        for (var item : resources) local.put(item.id(), item);
        var client =
                new OpenShiftClient(
                        "demo",
                        "ctx",
                        (args, op) -> {
                            assertEquals(
                                    List.of(
                                            "oc",
                                            "--request-timeout=60s",
                                            "--context",
                                            "ctx",
                                            "get"),
                                    args.subList(0, 5));
                            assertEquals("demo", args.get(args.indexOf("-n") + 1));
                            return runner.run(args, op);
                        });
        return new ManifestDiff().compare(local, new ClusterReader(client, "demo").read(local));
    }

    @Test
    void ignoresRuntimeFieldsAndSystemConfigMaps() throws Exception {
        var doc = config("app", "a");
        var report = compare((_, _) -> live(doc, config("kube-root-ca.crt", "x")), doc);
        assertEquals(1, report.equal());
        assertEquals(0, report.exitCode());
    }

    @Test
    void reportsDriftWithoutValues() throws Exception {
        var report =
                compare(
                        (_, _) -> live(config("app", "secret-live"), config("new", "test")),
                        config("app", "secret-local"),
                        config("deleted", "test"));
        assertEquals(1, report.exitCode());
        assertEquals(Set.of("ConfigMap/deleted"), report.missing());
        assertEquals(Set.of("ConfigMap/new"), report.additional());
        var text = new StringWriter();
        new DiffApplication(new PrintWriter(text, true)).print(report);
        assertTrue(text.toString().contains("/data/PASSWORD"));
        assertFalse(text.toString().contains("secret-"));
    }

    @Test
    void fallsBackToGetByNameIfListingDenied() throws Exception {
        var item = config("app", "a");
        var report =
                compare(
                        (args, _) -> {
                            if (!args.contains("app")) throw new IllegalStateException("Forbidden");
                            assertTrue(args.contains("--ignore-not-found=true"));
                            return Documents.JSON.writeValueAsBytes(
                                    Documents.JSON.readTree(live(item)).at("/items/0"));
                        },
                        item);
        assertEquals(1, report.equal());
        assertEquals(0, report.exitCode());
    }

    @Test
    void secretIsNeverListedAndForbiddenIsNotMissing() throws Exception {
        var secret = resource("Secret", "ca", "type: Opaque");
        var report =
                compare(
                        (args, _) -> {
                            assertEquals("ca", args.get(6));
                            throw new IllegalStateException("Forbidden");
                        },
                        secret);
        assertEquals(2, report.exitCode());
        assertTrue(report.missing().isEmpty());
        assertEquals(Set.of("Secret/ca"), report.unreadable());
    }

    @Test
    void missingNamedObject() throws Exception {
        var report =
                compare(
                        (args, _) -> {
                            assertTrue(args.contains("--ignore-not-found=true"));
                            return new byte[0];
                        },
                        resource("PersistentVolumeClaim", "db", "spec: {}"));
        assertEquals(Set.of("PersistentVolumeClaim/db"), report.missing());
        assertEquals(1, report.exitCode());
    }

    @Test
    void changedNodePort() throws Exception {
        var before =
                resource(
                        "Service",
                        "api",
                        "spec: {type: NodePort, ports: [{port: 80, nodePort: 31234}]}");
        var after =
                resource(
                        "Service",
                        "api",
                        "spec: {type: NodePort, ports: [{port: 80, nodePort: 31235}]}");
        var report = compare((_, _) -> live(after), before);
        assertEquals(List.of("/spec/ports/0/nodePort"), report.changed().get("Service/api"));
    }

    @Test
    void projectGuard(@TempDir Path temp) throws Exception {
        Documents.write(temp.resolve("cm.yaml"), List.of(config("api", "value").body()));
        Files.writeString(
                temp.resolve("kustomization.yaml"), "resources: [cm.yaml]\nnamespace: demo\n");
        assertThrows(IllegalStateException.class, () -> DiffApplication.readBuild(temp, "other"));
        assertEquals(1, DiffApplication.readBuild(temp, null).size());
    }

    @Test
    void unsupportedKindIsUnreadableWithoutCallingOc() throws Exception {
        var item = resource("Widget", "example", "{}");
        var report = compare((_, _) -> fail("unexpected request"), item);
        assertEquals(Set.of(item.id()), report.unreadable());
    }

    @Test
    void rejectsWrongKindNamespaceOrNameAfterInvalidList() throws Exception {
        var item = config("app", "a");
        for (var wrong :
                List.of(
                        resource("Service", "app", "metadata: {namespace: demo}"),
                        resource("ConfigMap", "app", "metadata: {namespace: other}"),
                        resource("ConfigMap", "other", "metadata: {namespace: demo}"))) {
            var report =
                    compare(
                            (args, _) ->
                                    args.contains("app")
                                            ? Documents.JSON.writeValueAsBytes(wrong.body())
                                            : "{\"items\":{}}".getBytes(),
                            item);
            assertEquals(Set.of(item.id()), report.unreadable());
            assertTrue(report.missing().isEmpty());
        }
    }

    @Test
    void rejectsEmptyDuplicateAndUnscopedBuilds() {
        String valid = "kind: ConfigMap\nmetadata: {name: app, namespace: demo}\n";
        for (String invalid :
                List.of("", valid + "---\n" + valid, "kind: ConfigMap\nmetadata: {name: app}"))
            assertThrows(
                    IllegalStateException.class,
                    () -> DiffApplication.parseBuild(invalid.getBytes(), null));
    }

    @Test
    void discardsPartialListWhenAnotherEntryHasWrongKind() throws Exception {
        var item = config("app", "a");
        var report =
                compare(
                        (args, _) -> {
                            if (args.contains("app"))
                                return Documents.JSON.writeValueAsBytes(
                                        Documents.JSON.readTree(live(item)).at("/items/0"));
                            return live(config("extra", "b"), resource("Service", "wrong", "{}"));
                        },
                        item);
        assertEquals(1, report.equal());
        assertTrue(report.additional().isEmpty());
    }
}
