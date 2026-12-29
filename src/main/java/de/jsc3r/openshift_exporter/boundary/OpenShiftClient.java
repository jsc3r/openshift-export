package de.jsc3r.openshift_exporter.boundary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.entity.Resource;

import java.nio.charset.StandardCharsets;
import java.util.*;

final class OpenShiftClient {

    static final String NETWORK = "networkpolicies.networking.k8s.io";

    static final List<String> TYPES =
            List.of(
                    NETWORK,
                    "ciliumnetworkpolicies.cilium.io",
                    "vaultstaticsecrets.secrets.hashicorp.com",
                    "certificates.cert-manager.io",
                    "poddisruptionbudgets.policy",
                    "routes.route.openshift.io",
                    "configmaps",
                    "deployments.apps",
                    "services",
                    "cronjobs.batch",
                    "secrets");

    @FunctionalInterface
    interface Runner {
        byte[] run(List<String> args, String operation) throws Exception;
    }

    private final Runner runner;

    private final String project;

    private final List<String> prefix = new ArrayList<>(List.of("oc", "--request-timeout=60s"));

    private final Map<String, Resource> items = new LinkedHashMap<>();

    OpenShiftClient(String project, String context) {
        this(project, context, Commands::run);
    }

    OpenShiftClient(String project, String context, Runner runner) {
        this.runner = runner;
        this.project = project;
        if (context != null) prefix.addAll(List.of("--context", context));
    }

    byte[] oc(String... args) throws Exception {
        var cmd = new ArrayList<>(prefix);
        cmd.addAll(List.of(args));
        return runner.run(cmd, "oc " + String.join(" ", args));
    }

    List<Resource> read() throws Exception {
        items.clear();
        var discovery = oc("api-resources", "--namespaced=true", "--verbs=list", "-o", "name");
        var available =
                new HashSet<>(new String(discovery, StandardCharsets.UTF_8).lines().toList());
        if (!available.contains(NETWORK))
            throw new IllegalStateException("NetworkPolicy API is missing.");
        for (String api : TYPES) {
            if (!available.contains(api)) {
                System.err.println("Note: API unavailable: " + api);
                continue;
            }
            byte[] data;
            try {
                data = oc("get", api, "-n", project, "-o", "json");
            } catch (IllegalStateException e) {
                if (!api.equals("secrets")) throw e;
                System.err.println("Warning: Secrets cannot be read. No secret templates will be generated.");
                continue;
            }
            JsonNode list = Documents.JSON.readTree(data).required("items");
            if (!list.isArray()) throw new IllegalStateException("Unexpected response for " + api);
            for (var entry : list) {
                Resource r = new Resource((ObjectNode) entry);
                if (r.retained()) items.put(r.id(), r);
            }
        }
        readDependencies();
        return List.copyOf(items.values());
    }

    private void readDependencies() throws Exception {
        for (var resource : List.copyOf(items.values())) {
            if (resource.workload()) {
                for (var volume : resource.template().at("/spec/volumes"))
                    fetch(
                            "PersistentVolumeClaim",
                            "persistentvolumeclaims",
                            volume.at("/persistentVolumeClaim/claimName"));
            }
            if (resource.kind().equals("Certificate")) readIssuer(resource);
        }
        // Dependency order: VaultStaticSecret → VaultAuth → VaultConnection → CA.
        follow(
                "VaultStaticSecret",
                "vaultAuthRef",
                "VaultAuth",
                "vaultauths.secrets.hashicorp.com");
        follow(
                "VaultAuth",
                "vaultConnectionRef",
                "VaultConnection",
                "vaultconnections.secrets.hashicorp.com");
        follow("VaultConnection", "caCertSecretRef", "Secret", "secrets");
    }

    private void readIssuer(Resource certificate) throws Exception {
        var issuer = certificate.spec().path("issuerRef");
        if ("Issuer".equals(issuer.path("kind").asText("Issuer"))
                && "cert-manager.io".equals(issuer.path("group").asText("cert-manager.io")))
            fetch("Issuer", "issuers.cert-manager.io", issuer.path("name"));
    }

    private void follow(String source, String field, String target, String api) throws Exception {
        for (var resource : List.copyOf(items.values()))
            if (resource.kind().equals(source)) fetch(target, api, resource.spec().path(field));
    }

    private void fetch(String kind, String api, JsonNode ref) throws Exception {
        String name = ref.asText("");
        if (name.startsWith(project + "/")) name = name.substring(project.length() + 1);
        if (name.isBlank() || name.contains("/")) return;
        String id = kind + "/" + Resource.safe(name);
        if (items.containsKey(id)) return;
        ObjectNode doc;
        try {
            doc =
                    Documents.JSON.readValue(
                            oc("get", api, name, "-n", project, "-o", "json"), ObjectNode.class);
        } catch (IllegalStateException e) {
            if (!kind.equals("Secret")) throw e;
            System.err.println(
                    "Warning: CA secret "
                            + project
                            + "/"
                            + name
                            + " cannot be read. Exporting without this CA bundle.");
            return;
        }
        Resource result = new Resource(doc);
        if (!result.id().equals(id) || !result.retained())
            throw new IllegalStateException("Cannot export dependency: " + id);
        items.put(id, result);
    }
}
