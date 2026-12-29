package de.jsc3r.openshift_exporter.control;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.entity.ExportPlan;
import de.jsc3r.openshift_exporter.entity.Resource;

import java.util.*;
import java.util.function.Consumer;

public final class ManifestExporter {
    private final String project;
    private final ManifestCleaner cleaner;

    public ManifestExporter(String project, Consumer<String> warning) {
        this.project = project;
        this.cleaner = new ManifestCleaner(warning);
    }

    public ExportPlan plan(List<Resource> input) throws Exception {
        var items = input.stream().filter(Resource::retained).sorted(Resource.SORT).toList();
        Map<String, List<ObjectNode>> output = new LinkedHashMap<>();
        var groups = new ComponentResolver(items);
        var secrets = new SecretPolicy(items);
        var deployments = new HashSet<String>();
        for (var r : items) if (r.kind().equals("Deployment")) deployments.add(groups.group(r));
        Map<String, List<ObjectNode>> files = new LinkedHashMap<>();
        Map<String, ObjectNode> expected = new TreeMap<>();
        for (var r : items) {
            if (!project.equals(r.meta().path("namespace").asText(project)))
                throw new IllegalStateException("Fremdes Projekt bei " + r.id());
            String group = groups.group(r);
            ObjectNode doc;
            if (r.kind().equals("Secret")) {
                if (!secrets.isBundle(r)) {
                    if (secrets.needsTemplate(r))
                        output.put(
                                "secret-templates/" + group + "/" + r.name() + ".yaml.example",
                                List.of(secrets.template(r)));
                    continue;
                }
                doc = secrets.bundle(r);
            } else doc = cleaner.clean(r);
            if (expected.putIfAbsent(r.id(), doc) != null)
                throw new IllegalStateException("Doppelte Ressource: " + r.id());
            if (Set.of("VaultAuth", "VaultConnection", "Issuer", "Secret").contains(r.kind()))
                group = ComponentResolver.SHARED;
            String stem = fileStem(r, group, deployments.contains(group));
            files.computeIfAbsent(group + "/" + stem + ".yaml", _ -> new ArrayList<>()).add(doc);
        }
        if (expected.isEmpty()) throw new IllegalStateException("Keine Ressourcen gefunden.");
        addKustomization(files, output);
        return new ExportPlan(output, expected);
    }

    private static String fileStem(Resource r, String group, boolean hasDeployment) {
        return switch (r.kind()) {
            case "Secret" -> "ca-bundle";
            case "VaultStaticSecret" -> "secret";
            case "PodDisruptionBudget" -> "pdb";
            case "PersistentVolumeClaim" -> "pvc";
            case "ConfigMap" ->
                    hasDeployment && !group.equals(ComponentResolver.SHARED)
                            ? "deployment"
                            : "configmap";
            default -> r.kind().toLowerCase(Locale.ROOT);
        };
    }

    private void addKustomization(
            Map<String, List<ObjectNode>> files, Map<String, List<ObjectNode>> output) {
        var config =
                JsonNodeFactory.instance
                        .objectNode()
                        .put("apiVersion", "kustomize.config.k8s.io/v1beta1")
                        .put("kind", "Kustomization");
        var paths = config.putArray("resources");
        for (var entry : files.entrySet()) {
            output.put("manifest/" + entry.getKey(), entry.getValue());
            paths.add(entry.getKey());
        }
        config.put("namespace", project);
        output.put("manifest/kustomization.yaml", List.of(config));
    }
}
