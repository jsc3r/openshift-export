package de.jsc3r.openshift_exporter.entity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.*;

public record Resource(ObjectNode body) {

    public static final Set<String> POLICIES = Set.of("NetworkPolicy", "CiliumNetworkPolicy");

    private static final List<String> ORDER =
            List.of(
                    "VaultConnection",
                    "VaultAuth",
                    "VaultStaticSecret",
                    "Secret",
                    "ConfigMap",
                    "PersistentVolumeClaim",
                    "Service",
                    "Route",
                    "Deployment",
                    "CronJob");

    public static final Comparator<Resource> SORT =
            Comparator.comparingInt(
                            (Resource r) ->
                                    ORDER.contains(r.kind())
                                            ? ORDER.indexOf(r.kind())
                                            : ORDER.size())
                    .thenComparing(Resource::kind)
                    .thenComparing(Resource::name);

    public static String safe(String value) {
        if (!value.matches("[A-Za-z0-9_][A-Za-z0-9_.-]*"))
            throw new IllegalStateException("Ungültiger Ressourcen- oder Verzeichnisname.");
        return value;
    }

    public String kind() {
        return safe(body.path("kind").asText());
    }

    public String name() {
        return safe(meta().path("name").asText());
    }

    public String id() {
        return kind() + "/" + name();
    }

    public JsonNode meta() {
        return body.path("metadata");
    }

    public JsonNode spec() {
        return body.path("spec");
    }

    public boolean workload() {
        return kind().equals("Deployment") || kind().equals("CronJob");
    }

    public JsonNode template() {
        return kind().equals("CronJob")
                ? spec().at("/jobTemplate/spec/template")
                : spec().path("template");
    }

    public boolean retained() {
        if (meta().hasNonNull("deletionTimestamp")) return false;
        if (POLICIES.contains(kind())) return true;
        for (var ref : meta().path("ownerReferences"))
            if (ref.path("controller").asBoolean()) return false;
        return !kind().equals("ConfigMap")
                || !Set.of("kube-root-ca.crt", "openshift-service-ca.crt").contains(name());
    }
}
