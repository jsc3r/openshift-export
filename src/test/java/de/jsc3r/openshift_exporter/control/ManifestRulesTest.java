package de.jsc3r.openshift_exporter.control;

import static de.jsc3r.openshift_exporter.Fixtures.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class ManifestRulesTest {
    @Test
    void preservesPortsAndHeadlessServices() throws Exception {
        var r =
                resource(
                        "Service",
                        "api",
                        """
                        spec:
                          type: LoadBalancer
                          clusterIP: 10.1.1.1
                          healthCheckNodePort: 31234
                          ports: [{port: 80, nodePort: 31235}, {port: 443, nodePort: 31236}]
                        """);
        var spec = new ManifestCleaner(_ -> {}).clean(r).get("spec");
        assertFalse(spec.has("clusterIP"));
        assertEquals(31234, spec.get("healthCheckNodePort").asInt());
        assertEquals(r.spec().get("ports"), spec.get("ports"));
        var headless = resource("Service", "db", "spec: {clusterIP: None}");
        assertEquals(
                "None",
                new ManifestCleaner(_ -> {}).clean(headless).at("/spec/clusterIP").asText());
    }

    @Test
    void tlsOnlyRemovedForOperator() throws Exception {
        var r =
                resource(
                        "Route",
                        "api",
                        "spec: {tls: {termination: edge, key: dummy, certificate: test}}");
        var cleaner = new ManifestCleaner(_ -> {});
        assertTrue(cleaner.clean(r).at("/spec/tls").has("key"));
        r.body()
                .withObject("/metadata/annotations")
                .put("cert-utils-operator.redhat-cop.io/certs-from-secret", "tls");
        var tls = cleaner.clean(r).at("/spec/tls");
        assertEquals(1, tls.size());
        assertEquals("edge", tls.get("termination").asText());
        assertTrue(r.spec().path("tls").has("key"));
    }

    @Test
    void claimKeepsStorageAndDropsBinding() throws Exception {
        var claim =
                resource(
                        "PersistentVolumeClaim",
                        "data",
                        """
                        metadata:
                          annotations: {pv.kubernetes.io/bind-completed: "yes", custom: keep}
                        status: {phase: Bound}
                        spec: {storageClassName: gold, volumeName: pv-1}
                        """);
        var clean = new ManifestCleaner(_ -> {}).clean(claim);
        assertFalse(clean.has("status"));
        assertFalse(clean.get("spec").has("volumeName"));
        assertEquals("gold", clean.at("/spec/storageClassName").asText());
        assertEquals(1, clean.at("/metadata/annotations").size());
    }

    @Test
    void groups() throws Exception {
        var api = deployment("api");
        var web = deployment("web");
        var cnp =
                resource(
                        "CiliumNetworkPolicy",
                        "c",
                        "spec: {endpointSelector: {matchLabels: {'k8s:app': api}}}");
        var global = resource("CiliumNetworkPolicy", "other", "specs: [{endpointSelector: {}}]");
        var np =
                resource(
                        "NetworkPolicy",
                        "n",
                        """
                        spec:
                          podSelector:
                            matchExpressions:
                            - {key: app, operator: In, values: [web]}
                            - {key: app, operator: NotIn, values: [api]}
                            - {key: skip, operator: DoesNotExist}
                            - {key: app, operator: Exists}
                        """);
        var service = resource("Service", "backend", "spec: {selector: {app: api}}");
        var route = resource("Route", "public", "spec: {to: {name: backend}}");
        var pdb =
                resource(
                        "PodDisruptionBudget",
                        "min",
                        "spec: {selector: {matchLabels: {app: web}}}");
        var resolver =
                new ComponentResolver(List.of(api, web, cnp, global, np, service, route, pdb));
        assertEquals("api", resolver.group(cnp));
        assertEquals("_shared", resolver.group(global));
        assertEquals("web", resolver.group(np));
        assertEquals("web", resolver.group(pdb));
        assertEquals("api", resolver.group(route));
        assertEquals("_shared", resolver.group(resource("ConfigMap", "vars", "{}")));
    }

    @Test
    void caRejectsExtraFields() throws Exception {
        var bad = resource("Secret", "ca", "stringData: {ca.crt: dummy, tls.key: dummy}");
        assertThrows(IllegalStateException.class, () -> new SecretPolicy(List.of()).bundle(bad));
    }
}
