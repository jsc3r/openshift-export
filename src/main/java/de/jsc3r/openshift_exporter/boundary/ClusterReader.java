package de.jsc3r.openshift_exporter.boundary;

import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.entity.*;

import java.util.*;

final class ClusterReader {
    private static final Map<String, String> APIS =
            Map.ofEntries(
                    Map.entry("Deployment", "deployments.apps"),
                    Map.entry("CronJob", "cronjobs.batch"),
                    Map.entry("Service", "services"),
                    Map.entry("ConfigMap", "configmaps"),
                    Map.entry("Route", "routes.route.openshift.io"),
                    Map.entry("NetworkPolicy", OpenShiftClient.NETWORK),
                    Map.entry("CiliumNetworkPolicy", "ciliumnetworkpolicies.cilium.io"),
                    Map.entry("Certificate", "certificates.cert-manager.io"),
                    Map.entry("Issuer", "issuers.cert-manager.io"),
                    Map.entry("VaultAuth", "vaultauths.secrets.hashicorp.com"),
                    Map.entry("VaultConnection", "vaultconnections.secrets.hashicorp.com"),
                    Map.entry("VaultStaticSecret", "vaultstaticsecrets.secrets.hashicorp.com"),
                    Map.entry("PodDisruptionBudget", "poddisruptionbudgets.policy"),
                    Map.entry("PersistentVolumeClaim", "persistentvolumeclaims"),
                    Map.entry("Secret", "secrets"));

    private final OpenShiftClient client;
    private final String project;

    ClusterReader(OpenShiftClient client, String project) {
        this.client = client;
        this.project = project;
    }

    ClusterSnapshot read(Map<String, Resource> local) throws Exception {
        var live = new TreeMap<String, Resource>();
        var unknown = new TreeSet<String>();
        var groups = new TreeMap<String, List<Resource>>();
        for (var item : local.values())
            groups.computeIfAbsent(item.kind(), _ -> new ArrayList<>()).add(item);
        for (var group : groups.entrySet()) {
            String api = APIS.get(group.getKey());
            if (api == null) {
                group.getValue().forEach(r -> unknown.add(r.id()));
                continue;
            }
            // Abhängigkeiten und CA-Secrets nur namentlich abrufen, wie beim Export.
            if (OpenShiftClient.TYPES.contains(api) && !api.equals("secrets")) {
                try {
                    live.putAll(readList(api, group.getKey(), local.keySet()));
                    continue;
                } catch (IllegalStateException unavailable) {
                    System.err.println(
                            "Liste nicht abrufbar: " + api + ". Prüfe nur exportierte Namen.");
                }
            }
            for (var item : group.getValue()) {
                try {
                    readByName(api, item).ifPresent(r -> live.put(item.id(), r));
                } catch (IllegalStateException failed) {
                    unknown.add(item.id());
                }
            }
        }
        return new ClusterSnapshot(live, unknown);
    }

    // Erst vollständig validierte Listen übernehmen, sonst nur die einzelnen Namen prüfen.
    private Map<String, Resource> readList(String api, String kind, Set<String> desired)
            throws Exception {
        var items =
                Documents.JSON
                        .readTree(client.oc("get", api, "-n", project, "-o", "json"))
                        .path("items");
        if (!items.isArray()) throw new IllegalStateException("Ungültige Liste: " + api);
        var result = new HashMap<String, Resource>();
        for (var node : items) {
            var resource = checked((ObjectNode) node, kind);
            if (desired.contains(resource.id()) || resource.retained())
                result.put(resource.id(), resource);
        }
        return result;
    }

    private Optional<Resource> readByName(String api, Resource item) throws Exception {
        byte[] data =
                client.oc(
                        "get",
                        api,
                        item.name(),
                        "-n",
                        project,
                        "--ignore-not-found=true",
                        "-o",
                        "json");
        // Nur ein erfolgreicher Aufruf ohne Objekt bedeutet "fehlt".
        if (data.length == 0) return Optional.empty();
        var resource = checked(Documents.JSON.readValue(data, ObjectNode.class), item.kind());
        if (!resource.id().equals(item.id())) throw new IllegalStateException("Falsche Ressource");
        return Optional.of(resource);
    }

    private Resource checked(ObjectNode doc, String kind) {
        var resource = new Resource(doc);
        if (!kind.equals(resource.kind())
                || !project.equals(resource.meta().path("namespace").asText()))
            throw new IllegalStateException("Unerwartete Antwort für " + kind);
        return resource;
    }
}
