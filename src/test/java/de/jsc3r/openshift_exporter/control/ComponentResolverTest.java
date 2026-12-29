package de.jsc3r.openshift_exporter.control;

import static de.jsc3r.openshift_exporter.Fixtures.*;

import static org.junit.jupiter.api.Assertions.*;

import de.jsc3r.openshift_exporter.entity.Resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.util.List;

class ComponentResolverTest {
    private final ManifestExporter exporter = new ManifestExporter("demo", msg -> fail(msg));

    @Test
    void cronJobLinksProjectedVolumesAndInitContainerReferences() throws Exception {
        var job =
                resource(
                        "CronJob",
                        "backup",
                        """
                        spec:
                          jobTemplate:
                            metadata: {creationTimestamp: null}
                            spec:
                              template:
                                spec:
                                  imagePullSecrets: [{name: pull}]
                                  securityContext: {}
                                  serviceAccount: old
                                  serviceAccountName: backup
                                  volumes:
                                  - projected:
                                      sources:
                                      - secret: {name: projected}
                                      - configMap: {name: settings}
                                  initContainers:
                                  - name: init
                                    resources: {}
                                    env:
                                    - valueFrom: {configMapKeyRef: {name: env}}
                                    - valueFrom: {secretKeyRef: {name: auth}}
                                  containers:
                                  - name: main
                                    resources: {requests: {cpu: 100m}}
                        """);
        var resolver = new ComponentResolver(List.of(job));
        for (String name : List.of("pull", "projected", "auth"))
            assertEquals("backup", resolver.group(resource("Secret", name, "{}")));
        for (String name : List.of("env", "settings"))
            assertEquals("backup", resolver.group(resource("ConfigMap", name, "{}")));
        var clean = exporter.plan(List.of(job)).expected().get(job.id());
        assertTrue(clean.at("/spec/jobTemplate/metadata").isEmpty());
        var pod = clean.at("/spec/jobTemplate/spec/template/spec");
        assertFalse(pod.has("securityContext"));
        assertEquals("old", pod.path("serviceAccount").asText());
        assertFalse(pod.at("/initContainers/0").has("resources"));
        assertEquals("100m", pod.at("/containers/0/resources/requests/cpu").asText());
    }

    @Test
    void groupsDependenciesAndKeepsStandaloneConfigMapsSeparate() throws Exception {
        var app = deployment("api");
        app.body().withObject("/spec/template/spec/securityContext").put("runAsNonRoot", true);
        var plan =
                exporter.plan(
                        List.of(
                                app,
                                resource("Certificate", "cert", "spec: {secretName: password}"),
                                resource(
                                        "PersistentVolumeClaim",
                                        "data",
                                        "spec: {volumeName: bound}"),
                                resource(
                                        "PodDisruptionBudget",
                                        "limit",
                                        "spec: {selector: {matchLabels: {app: api}}}"),
                                resource(
                                        "ConfigMap",
                                        "config",
                                        "metadata: {labels: {app: other}}")));
        for (String file : List.of("api/certificate", "api/pvc", "api/pdb", "other/configmap"))
            assertTrue(plan.files().containsKey("manifest/" + file + ".yaml"), file);
        assertTrue(
                plan.expected()
                        .get(app.id())
                        .at("/spec/template/spec/securityContext/runAsNonRoot")
                        .asBoolean());
        var shared =
                exporter.plan(List.of(deployment("_shared"), resource("ConfigMap", "vars", "{}")));
        assertTrue(shared.files().containsKey("manifest/_shared/configmap.yaml"));
    }

    @Test
    void resolvesAlternateBackendsAndUnmatchedPolicies() throws Exception {
        var service = resource("Service", "api", "spec: {}");
        var route =
                resource(
                        "Route",
                        "public",
                        "spec: {to: {name: missing}, alternateBackends: [{name: api}]}");
        var resolver = new ComponentResolver(List.of(route, service, deployment("api")));
        assertEquals("api", resolver.group(route));
        for (String kind : List.of("NetworkPolicy", "PodDisruptionBudget"))
            assertEquals("_shared", resolver.group(resource(kind, "api", "{}")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{matchLabels: {'custom:app': api}}",
                "{matchLabels: {io.cilium.foo: api}}",
                "{matchLabels: {io.kubernetes.foo: api}}",
                "{matchLabels: {missing: api}}",
                "{matchLabels: {app: other}}"
            })
    void unresolvedCiliumRulesStaySharedEvenWithAppLabel(String selector) throws Exception {
        var rule =
                resource(
                        "CiliumNetworkPolicy",
                        "rules",
                        "metadata: {labels: {app: api}}\nspec: {endpointSelector: "
                                + selector
                                + "}");
        assertEquals(
                "_shared", new ComponentResolver(List.of(deployment("api"), rule)).group(rule));
    }

    @ParameterizedTest
    @CsvSource({
        "NotIn,api,_shared",
        "NotIn,web,api",
        "Exists,api,api",
        "DoesNotExist,api,_shared",
        "Unsupported,api,_shared"
    })
    void evaluatesCiliumExpressions(String operator, String value, String expected)
            throws Exception {
        var rule =
                resource(
                        "CiliumNetworkPolicy",
                        "rules",
                        """
                        spec:
                          endpointSelector:
                            matchExpressions: [{key: 'k8s:app', operator: %s, values: [%s]}]
                        """
                                .formatted(operator, value));
        assertEquals(expected, new ComponentResolver(List.of(deployment("api"), rule)).group(rule));
    }

    @Test
    void rejectsUnsafeEmptyAndForeignExports() throws Exception {
        assertThrows(IllegalStateException.class, () -> Resource.safe("../outside"));
        assertThrows(IllegalStateException.class, () -> exporter.plan(List.of()));
        var other = resource("ConfigMap", "vars", "metadata: {namespace: other}");
        assertThrows(IllegalStateException.class, () -> exporter.plan(List.of(other)));
    }

    @Test
    void controllerOwnershipExcludesGeneratedResourcesExceptPolicies() throws Exception {
        String owned = "metadata: {ownerReferences: [{controller: true}]}";
        assertFalse(resource("Service", "generated", owned).retained());
        assertTrue(resource("NetworkPolicy", "managed", owned).retained());
        assertTrue(
                resource("Service", "linked", "metadata: {ownerReferences: [{controller: false}]}")
                        .retained());
    }

    @Test
    void emptySelectorAndMissingLabelDoNotIdentifyOneApp() throws Exception {
        var policy = resource("NetworkPolicy", "policy", "spec: {podSelector: {}}");
        assertEquals(
                "_shared", new ComponentResolver(List.of(deployment("api"), policy)).group(policy));
        var expr =
                resource(
                        "NetworkPolicy",
                        "exists",
                        "spec: {podSelector: {matchExpressions: [{key: tier, operator: Exists}]}}");
        assertFalse(
                ComponentResolver.matches(
                        expr.spec().path("podSelector"),
                        deployment("api").template().at("/metadata/labels")));
    }
}
