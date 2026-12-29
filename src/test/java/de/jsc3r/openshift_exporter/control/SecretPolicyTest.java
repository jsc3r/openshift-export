package de.jsc3r.openshift_exporter.control;

import static de.jsc3r.openshift_exporter.Fixtures.*;

import static org.junit.jupiter.api.Assertions.*;

import de.jsc3r.openshift_exporter.entity.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.*;
import java.util.*;

class SecretPolicyTest {
    private final SecretPolicy policy = new SecretPolicy(List.of());

    @Test
    void managedSecretsDoNotProduceTemplates() throws Exception {
        var certificate = resource("Certificate", "api", "spec: {secretName: tls}");
        var managed = new SecretPolicy(List.of(certificate));
        for (String name : List.of("tls", "default-dockercfg-x", "sh.helm.release.v1.app"))
            assertFalse(managed.needsTemplate(resource("Secret", name, "{}")));
        assertFalse(
                managed.needsTemplate(
                        resource("Secret", "token", "type: kubernetes.io/service-account-token")));
        assertFalse(
                managed.needsTemplate(
                        resource(
                                "Secret",
                                "cert",
                                "metadata: {annotations: {cert-manager.io/certificate-name:"
                                    + " api}}")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "type: kubernetes.io/tls",
                "data: {}\nstringData: {}",
                "data: {password: abc}",
                "stringData: {ca.crt: invalid}",
                "stringData: {ca.crt: '-----BEGIN CERTIFICATE-----AAAA-----END"
                    + " CERTIFICATE-----extra'}"
            })
    void rejectsNonBundleSecrets(String yaml) throws Exception {
        var secret = resource("Secret", "ca", yaml);
        assertThrows(IllegalStateException.class, () -> policy.bundle(secret));
    }

    private Resource bundle(String text) throws Exception {
        var secret =
                resource(
                        "Secret",
                        "ca",
                        "metadata: {annotations: {argocd.argoproj.io/sync-options:"
                            + " 'SkipDryRunOnMissingResource=true'}}");
        secret.body().putObject("stringData").put("ca.crt", text);
        return secret;
    }

    @Test
    void rejectsHiddenBytesAfterDerCertificate() throws Exception {
        String pem = Files.readString(Path.of("src/test/resources/test-ca.pem"));
        byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----.*-----", ""));
        var padded = Base64.getEncoder().encodeToString(Arrays.copyOf(der, der.length + 1));
        var secret =
                bundle("-----BEGIN CERTIFICATE-----\n" + padded + "\n-----END CERTIFICATE-----");
        assertThrows(IllegalStateException.class, () -> policy.bundle(secret));
    }

    private DiffReport compare(Resource desired, Resource live) {
        return new ManifestDiff()
                .compare(
                        Map.of(desired.id(), desired),
                        new ClusterSnapshot(Map.of(live.id(), live), Set.of()));
    }

    @Test
    void diffNormalizesPemAndNeverReportsSecretContents() throws Exception {
        var live = bundle(Files.readString(Path.of("src/test/resources/test-ca.pem")));
        var local = new Resource(policy.bundle(live));
        assertEquals(live.meta(), local.meta());
        assertEquals(0, compare(local, live).exitCode());
        var invalid = compare(local, bundle("sensitive"));
        assertEquals(List.of("/data (kein gültiges CA-Bundle)"), invalid.changed().get(local.id()));
    }

    @Test
    void routeCleanupHandlesGeneratedHostsAndTlsWithoutKeys() throws Exception {
        var cleaner = new ManifestCleaner(msg -> fail(msg));
        var generated =
                resource(
                        "Route",
                        "api",
                        """
                        metadata: {annotations: {openshift.io/host.generated: 'true'}}
                        spec: {host: assigned}
                        """);
        var clean = cleaner.clean(generated);
        assertFalse(clean.at("/spec").has("host"));
        assertFalse(clean.at("/metadata").has("annotations"));
        var route = resource("Route", "api", "spec: {tls: {termination: edge}}");
        assertEquals(route.body(), cleaner.clean(route));
        var live = resource("Route", "api", "spec: {tls: {key: private, termination: edge}}");
        assertEquals(List.of("/spec/tls/key"), compare(route, live).changed().get(route.id()));
    }

    @Test
    void diffReportsTypeChangesDeletionAndAdditionalObjects() throws Exception {
        var local = resource("Service", "api", "spec: {selector: {app: api}, ports: [80]}");
        var live =
                resource(
                        "Service",
                        "api",
                        "metadata: {deletionTimestamp: now}\nspec: {selector: null, ports: null}");
        assertEquals(
                List.of("/spec/ports", "/spec/selector", "/metadata/deletionTimestamp"),
                compare(local, live).changed().get(local.id()));
        var snapshot = new ClusterSnapshot(Map.of(local.id(), local), Set.of());
        assertEquals(1, new ManifestDiff().compare(Map.of(), snapshot).exitCode());
    }
}
