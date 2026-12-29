package de.jsc3r.openshift_exporter.control;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import de.jsc3r.openshift_exporter.entity.Resource;

import java.util.*;

final class ComponentResolver {

    static final String SHARED = "_shared";

    private record Pod(String app, JsonNode labels) {}

    private final List<Pod> pods = new ArrayList<>();

    private final Map<String, Set<String>> refs = new HashMap<>();

    ComponentResolver(List<Resource> input) {
        for (var r : input) if (r.workload()) workload(r);
        for (var r : input) resolveTargets(r);
        resolveRoutes(input);
    }

    private void resolveTargets(Resource r) {
        var spec = r.spec();
        switch (r.kind()) {
            case "NetworkPolicy" -> select(r, spec.path("podSelector"), false);
            case "PodDisruptionBudget" -> select(r, spec.path("selector"), false);
            case "Service" -> {
                if (!spec.path("selector").isEmpty()) {
                    var selector = JsonNodeFactory.instance.objectNode();
                    selector.set("matchLabels", spec.get("selector"));
                    select(r, selector, false);
                }
            }
            case "CiliumNetworkPolicy" -> {
                if (!spec.isEmpty()) select(r, spec.path("endpointSelector"), true);
                for (var rule : r.body().path("specs"))
                    select(r, rule.path("endpointSelector"), true);
            }
            case "Certificate" -> bySecret(r, spec.path("secretName"));
            case "VaultStaticSecret" -> bySecret(r, spec.at("/destination/name"));
        }
    }

    private void resolveRoutes(List<Resource> input) {
        Map<String, String> services = new HashMap<>();
        for (var r : input) if (r.kind().equals("Service")) services.put(r.name(), group(r));
        for (var r : input)
            if (r.kind().equals("Route")) {
                link(r.id(), services.get(r.spec().at("/to/name").asText()));
                for (var target : r.spec().path("alternateBackends"))
                    link(r.id(), services.get(target.path("name").asText()));
            }
    }

    private void link(String id, String app) {
        if (app != null) refs.computeIfAbsent(id, _ -> new HashSet<>()).add(app);
    }

    private void bySecret(Resource r, JsonNode name) {
        for (String app : refs.getOrDefault("Secret/" + name.asText(), Set.of())) link(r.id(), app);
    }

    private String label(JsonNode labels) {
        return labels.path("app").asText(labels.path("app.kubernetes.io/name").asText(""));
    }

    String group(Resource r) {
        var targets = refs.get(r.id());
        if (targets != null) return targets.size() == 1 ? targets.iterator().next() : SHARED;
        if (Resource.POLICIES.contains(r.kind()) || r.kind().equals("PodDisruptionBudget"))
            return SHARED;
        String label = label(r.meta().path("labels"));
        if (!label.isBlank()) return Resource.safe(label);
        return pods.stream().anyMatch(p -> p.app.equals(r.name())) ? r.name() : SHARED;
    }

    private void workload(Resource r) {
        var labels = r.template().at("/metadata/labels");
        String app =
                Resource.safe(
                        List.of(label(r.meta().path("labels")), label(labels), r.name()).stream()
                                .filter(s -> !s.isBlank())
                                .findFirst()
                                .orElseThrow());
        link(r.id(), app);
        pods.add(new Pod(app, labels));
        var pod = r.template().path("spec");
        for (var pull : pod.path("imagePullSecrets")) reference("Secret", pull.path("name"), app);
        for (var volume : pod.path("volumes")) {
            reference("PersistentVolumeClaim", volume.at("/persistentVolumeClaim/claimName"), app);
            source(volume, app);
            for (var src : volume.at("/projected/sources")) source(src, app);
        }
        for (String field : List.of("containers", "initContainers")) {
            for (var container : pod.path(field)) {
                for (var entry : container.path("envFrom")) {
                    reference("ConfigMap", entry.at("/configMapRef/name"), app);
                    reference("Secret", entry.at("/secretRef/name"), app);
                }
                for (var entry : container.path("env")) {
                    reference("ConfigMap", entry.at("/valueFrom/configMapKeyRef/name"), app);
                    reference("Secret", entry.at("/valueFrom/secretKeyRef/name"), app);
                }
            }
        }
    }

    private void source(JsonNode source, String app) {
        reference("ConfigMap", source.at("/configMap/name"), app);
        reference("Secret", source.at("/secret/secretName"), app);
        reference("Secret", source.at("/secret/name"), app);
    }

    private void reference(String kind, JsonNode name, String app) {
        if (name.isTextual()) link(kind + "/" + name.asText(), app);
    }

    private void select(Resource resource, JsonNode selector, boolean cilium) {
        if (selector.path("matchLabels").isEmpty() && selector.path("matchExpressions").isEmpty()) {
            if (cilium) link(resource.id(), SHARED);
            return;
        }
        if (cilium && hasUnresolvedKeys(selector)) {
            link(resource.id(), SHARED);
            return;
        }
        boolean found = false;
        for (var pod : pods)
            if (matches(selector, pod.labels)) {
                found = true;
                link(resource.id(), pod.app);
            }
        if (cilium && !found) link(resource.id(), SHARED);
    }

    private boolean hasUnresolvedKeys(JsonNode selector) {
        var keys = new HashSet<String>();
        selector.path("matchLabels").fieldNames().forEachRemaining(keys::add);
        for (var expr : selector.path("matchExpressions")) keys.add(expr.path("key").asText());
        for (String key : keys) {
            String label = bare(key);
            if (label.contains(":")
                    || label.startsWith("io.cilium.")
                    || label.startsWith("io.kubernetes.")
                    || pods.stream().noneMatch(p -> p.labels.has(label))) return true;
        }
        return false;
    }

    private static String bare(String key) {
        return key.replaceFirst("^(k8s|any):", "");
    }

    static boolean matches(JsonNode selector, JsonNode labels) {
        for (var e : selector.path("matchLabels").properties())
            if (!e.getValue().equals(labels.get(bare(e.getKey())))) return false;
        for (var expr : selector.path("matchExpressions")) {
            var actual = labels.get(bare(expr.path("key").asText()));
            boolean in = false;
            for (var value : expr.path("values")) if (value.equals(actual)) in = true;
            boolean ok =
                    switch (expr.path("operator").asText()) {
                        case "In" -> in;
                        case "NotIn" -> !in;
                        case "Exists" -> actual != null;
                        case "DoesNotExist" -> actual == null;
                        default -> false;
                    };
            if (!ok) return false;
        }
        return true;
    }
}
