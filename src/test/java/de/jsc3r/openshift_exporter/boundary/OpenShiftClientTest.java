package de.jsc3r.openshift_exporter.boundary;

import static de.jsc3r.openshift_exporter.Fixtures.resource;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class OpenShiftClientTest {
    private static OpenShiftClient certificates(OpenShiftClient.Runner issuerResponse) {
        return new OpenShiftClient(
                "demo",
                null,
                (cmd, operation) -> {
                    if (cmd.contains("api-resources"))
                        return String.join("\n", OpenShiftClient.TYPES).getBytes();
                    if (!cmd.contains("issuers.cert-manager.io")
                            && !cmd.contains("certificates.cert-manager.io"))
                        return "{\"items\":[]}".getBytes();
                    if (cmd.contains("certificates.cert-manager.io")) {
                        var items = Documents.JSON.createArrayNode();
                        for (String ref :
                                List.of(
                                        "name: demo/root",
                                        "name: root",
                                        "name: other/root",
                                        "name: global, kind: ClusterIssuer",
                                        "name: external, group: example.org",
                                        "name: ''")) {
                            items.add(
                                    resource(
                                                    "Certificate",
                                                    "cert-" + items.size(),
                                                    "spec: {issuerRef: {" + ref + "}}")
                                            .body());
                        }
                        items.add(
                                resource(
                                                "Certificate",
                                                "deleted",
                                                "metadata: {deletionTimestamp: now}")
                                        .body());
                        return Documents.JSON.writeValueAsBytes(Map.of("items", items));
                    }
                    assertTrue(cmd.contains("issuers.cert-manager.io"));
                    assertTrue(cmd.contains("root"));
                    return issuerResponse.run(cmd, operation);
                });
    }

    @Test
    void readsEachLocalIssuerOnceAndSkipsDeletedCertificates() throws Exception {
        var requests = new ArrayList<String>();
        var result =
                certificates(
                                (_, op) -> {
                                    requests.add(op);
                                    return Documents.JSON.writeValueAsBytes(
                                            resource("Issuer", "root", "{}").body());
                                })
                        .read();
        assertEquals(1, requests.size());
        assertEquals(7, result.size());
        assertEquals("Issuer/root", result.getLast().id());
        assertTrue(result.stream().noneMatch(r -> r.name().equals("deleted")));
    }

    @Test
    void rejectsMismatchedOrDeletedIssuer() throws Exception {
        for (var invalid :
                List.of(
                        resource("Issuer", "other", "{}"),
                        resource("Issuer", "root", "metadata: {deletionTimestamp: now}"))) {
            var client = certificates((_, _) -> Documents.JSON.writeValueAsBytes(invalid.body()));
            var error = assertThrows(IllegalStateException.class, client::read);
            assertTrue(error.getMessage().contains("Issuer/root"));
        }
    }

    @Test
    void propagatesDeniedRequiredReads() {
        var denied = new IllegalStateException("Forbidden");
        var client =
                new OpenShiftClient(
                        "demo",
                        null,
                        (cmd, _) -> {
                            if (cmd.contains("api-resources"))
                                return OpenShiftClient.NETWORK.getBytes();
                            throw denied;
                        });
        assertSame(denied, assertThrows(IllegalStateException.class, client::read));
        var dependency =
                certificates(
                        (_, _) -> {
                            throw denied;
                        });
        assertSame(denied, assertThrows(IllegalStateException.class, dependency::read));
    }

    @Test
    void rejectsNonArrayItems() {
        var client =
                new OpenShiftClient(
                        "demo",
                        null,
                        (cmd, _) ->
                                (cmd.contains("api-resources")
                                                ? OpenShiftClient.NETWORK
                                                : "{\"items\":{}}")
                                        .getBytes());
        assertThrows(IllegalStateException.class, client::read);
    }
}
