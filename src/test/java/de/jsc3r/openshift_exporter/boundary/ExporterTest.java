package de.jsc3r.openshift_exporter.boundary;

import static de.jsc3r.openshift_exporter.Fixtures.*;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import picocli.CommandLine;

import java.nio.file.*;
import java.util.*;

class ExporterTest {
    @Test
    void cli() {
        var cli = new ExportApplication();
        var cmd = new CommandLine(cli);
        cmd.parseArgs("-p", "demo");
        assertNull(cli.context);
        cmd.parseArgs("--project", "one", "--context", "test");
        assertEquals("one", cli.project);
        cmd.parseArgs("-p", "two", "-c", "live");
        assertEquals("live", cli.context);
        assertThrows(
                CommandLine.ParameterException.class,
                () -> cmd.parseArgs("-p", "demo", "--verify"));
        assertThrows(CommandLine.ParameterException.class, () -> cmd.parseArgs("-c", "live"));
    }

    @Test
    void existingDirectoryStopsBeforeRead(@TempDir Path tmp) throws Exception {
        Files.createDirectory(tmp.resolve("export"));
        assertThrows(
                IllegalStateException.class,
                () -> new ExportDirectory("demo").export(tmp, () -> fail("Clusterzugriff")));
    }

    @Test
    void duplicateResourceLeavesNoOutput(@TempDir Path tmp) throws Exception {
        var test = resource("ConfigMap", "demo", "data: {test: ok}");
        assertThrows(
                IllegalStateException.class,
                () -> new ExportDirectory("demo").export(tmp, () -> List.of(test, test)));
        try (var contents = Files.list(tmp)) {
            assertEquals(0, contents.count());
        }
    }

    @Test
    void exportAndVerify(@TempDir Path tmp) throws Exception {
        var resources =
                List.of(
                        deployment("api"),
                        resource("ConfigMap", "vars", "data: {FLAG: 'true', ID: '001'}"),
                        resource("Secret", "manual", "data: {password: RESTRICTED}"),
                        resource("Secret", "password", "data: {password: RESTRICTED}"),
                        resource(
                                "VaultStaticSecret",
                                "vault",
                                "apiVersion: secrets.hashicorp.com/v1beta1\n"
                                    + "spec: {destination: {name: password}}"));
        new ExportDirectory("demo").export(tmp, () -> resources);
        var root = tmp.resolve("export/manifest/api");
        assertTrue(Files.exists(root.resolve("secret.yaml")));
        var contents = Files.readString(root.resolve("deployment.yaml"));
        assertTrue(contents.contains("ConfigMap") && contents.contains("Deployment"));
        assertFalse(contents.contains("resourceVersion") || contents.contains("restartPolicy"));
        try (var files = Files.walk(tmp)) {
            var paths = files.filter(Files::isRegularFile).toList();
            assertEquals(1, paths.stream().filter(p -> p.toString().endsWith(".example")).count());
            for (var path : paths) assertFalse(Files.readString(path).contains("RESTRICTED"));
        }
    }

    @Test
    void discoveryAndDependencies() throws Exception {
        var calls = new ArrayList<String>();
        var deployment = deployment("api");
        var client =
                new OpenShiftClient(
                        "demo",
                        "ctx",
                        (cmd, operation) -> {
                            assertTrue(cmd.contains("--context") && cmd.contains("ctx"));
                            if (cmd.contains("api-resources"))
                                return String.join("\n", OpenShiftClient.TYPES).getBytes();
                            assertTrue(cmd.contains("-n") && cmd.contains("demo"));
                            var api = cmd.get(cmd.indexOf("get") + 1);
                            calls.add(api);
                            return switch (api) {
                                case "deployments.apps" ->
                                        Documents.JSON.writeValueAsBytes(
                                                Map.of("items", List.of(deployment.body())));
                                case "persistentvolumeclaims" -> {
                                    assertTrue(cmd.contains("data"));
                                    yield Documents.JSON.writeValueAsBytes(
                                            resource("PersistentVolumeClaim", "data", "{}").body());
                                }
                                case "vaultstaticsecrets.secrets.hashicorp.com" ->
                                        Documents.JSON.writeValueAsBytes(
                                                Map.of(
                                                        "items",
                                                        List.of(
                                                                resource(
                                                                                "VaultStaticSecret",
                                                                                "vault",
                                                                                "spec:"
                                                                                    + " {vaultAuthRef:"
                                                                                    + " auth}")
                                                                        .body())));
                                case "vaultauths.secrets.hashicorp.com" ->
                                        Documents.JSON.writeValueAsBytes(
                                                resource(
                                                                "VaultAuth",
                                                                "auth",
                                                                "spec: {vaultConnectionRef: con}")
                                                        .body());
                                case "vaultconnections.secrets.hashicorp.com" ->
                                        Documents.JSON.writeValueAsBytes(
                                                resource("VaultConnection", "con", "spec: {}")
                                                        .body());
                                default -> "{\"items\":[]}".getBytes();
                            };
                        });
        assertEquals(5, client.read().size());
        assertTrue(calls.containsAll(OpenShiftClient.TYPES));
        assertEquals(1, Collections.frequency(calls, "persistentvolumeclaims"));
        assertTrue(calls.stream().noneMatch(s -> s.contains("rbac")));
    }

    @Test
    void mandatoryNetworkPolicyAndVerification(@TempDir Path tmp) throws Exception {
        var client = new OpenShiftClient("demo", null, (_, _) -> "services".getBytes());
        assertThrows(IllegalStateException.class, client::read);
        Documents.write(tmp.resolve("cm.yaml"), List.of(resource("ConfigMap", "x", "{}").body()));
        Files.writeString(
                tmp.resolve("kustomization.yaml"), "resources: [cm.yaml]\nnamespace: demo\n");
        assertThrows(
                IllegalStateException.class,
                () -> Documents.verify(Documents.build(tmp), "demo", Map.of()));
    }

    private OpenShiftClient vaultClient(ObjectNode secret) {
        return new OpenShiftClient(
                "demo",
                null,
                (cmd, operation) -> {
                    if (cmd.contains("api-resources"))
                        return String.join("\n", OpenShiftClient.TYPES).getBytes();
                    var api = cmd.get(cmd.indexOf("get") + 1);
                    return switch (api) {
                        case "vaultstaticsecrets.secrets.hashicorp.com" ->
                                Documents.JSON.writeValueAsBytes(
                                        Map.of(
                                                "items",
                                                List.of(
                                                        resource(
                                                                        "VaultStaticSecret",
                                                                        "vault",
                                                                        "spec: {vaultAuthRef:"
                                                                            + " auth}")
                                                                .body())));
                        case "vaultauths.secrets.hashicorp.com" ->
                                Documents.JSON.writeValueAsBytes(
                                        resource(
                                                        "VaultAuth",
                                                        "auth",
                                                        "spec: {vaultConnectionRef: con}")
                                                .body());
                        case "vaultconnections.secrets.hashicorp.com" ->
                                Documents.JSON.writeValueAsBytes(
                                        resource(
                                                        "VaultConnection",
                                                        "con",
                                                        "spec: {caCertSecretRef: root-ca}")
                                                .body());
                        case "secrets" -> {
                            if (!cmd.contains("root-ca") || secret == null)
                                throw new IllegalStateException("Forbidden");
                            yield Documents.JSON.writeValueAsBytes(secret);
                        }
                        default -> "{\"items\":[]}".getBytes();
                    };
                });
    }

    @Test
    void missingCaPermissionKeepsReference(@TempDir Path tmp) throws Exception {
        var warnings = new java.io.ByteArrayOutputStream();
        var original = System.err;
        try (var stream = new java.io.PrintStream(warnings)) {
            System.setErr(stream);
            new ExportDirectory("demo").export(tmp, vaultClient(null)::read);
        } finally {
            System.setErr(original);
        }
        assertTrue(warnings.toString().contains("Warnung: CA-Secret demo/root-ca"));
        var shared = tmp.resolve("export/manifest/_shared");
        assertFalse(Files.exists(shared.resolve("ca-bundle.yaml")));
        var connection = Documents.YAML.readTree(shared.resolve("vaultconnection.yaml").toFile());
        assertEquals("root-ca", connection.at("/spec/caCertSecretRef").asText());
    }

    @Test
    void namedCaReadWorksWithoutListPermission(@TempDir Path tmp) throws Exception {
        var pem = Files.readString(Path.of("src/test/resources/test-ca.pem"));
        var secret = resource("Secret", "root-ca", "{}").body();
        secret.putObject("data").put("ca.crt", Base64.getEncoder().encodeToString(pem.getBytes()));
        new ExportDirectory("demo").export(tmp, vaultClient(secret)::read);
        var bundle =
                Documents.YAML.readTree(
                        tmp.resolve("export/manifest/_shared/ca-bundle.yaml").toFile());
        assertEquals(secret.get("data"), bundle.get("data"));
    }
}
