package de.jsc3r.openshift_exporter.control;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.entity.Resource;

import java.util.*;

final class ManifestCleaner {

    private final java.util.function.Consumer<String> warning;

    ManifestCleaner(java.util.function.Consumer<String> warning) {
        this.warning = warning;
    }

    private static final Set<String> GENERATED =
            Set.of(
                    "kubectl.kubernetes.io/last-applied-configuration",
                    "deployment.kubernetes.io/revision",
                    "deployment.openshift.io/revision",
                    "openshift.io/generated-by",
                    "openshift.io/host.generated",
                    "pv.kubernetes.io/bind-completed",
                    "pv.kubernetes.io/bound-by-controller",
                    "volume.kubernetes.io/selected-node",
                    "volume.kubernetes.io/storage-provisioner",
                    "volume.beta.kubernetes.io/storage-provisioner",
                    "openshift.io/internal-registry-pull-secret-ref",
                    "argocd.argoproj.io/tracking-id",
                    "kubernetes.io/change-cause");

    private static final String CERT_REF = "cert-utils-operator.redhat-cop.io/certs-from-secret";

    private ObjectNode ordered(ObjectNode input, String order) {
        var result = JsonNodeFactory.instance.objectNode();
        for (String key : order.split(" ")) if (input.has(key)) result.set(key, input.get(key));
        input.properties().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> result.set(e.getKey(), e.getValue()));
        return result;
    }

    private ObjectNode metadata(JsonNode original) {
        var meta = JsonNodeFactory.instance.objectNode();
        if (original.hasNonNull("name")) meta.set("name", original.get("name"));
        for (String field : List.of("labels", "annotations")) {
            if (original.path(field) instanceof ObjectNode map) {
                var entries = ordered(map, "");
                if (field.equals("annotations")) entries.remove(GENERATED);
                if (!entries.isEmpty()) meta.set(field, entries);
            }
        }
        return meta;
    }

    ObjectNode clean(Resource raw) {
        var doc = raw.body().deepCopy();
        doc.remove("status");
        doc.set("metadata", metadata(raw.meta()));
        var annotations = raw.meta().path("annotations");
        if (doc.get("spec") instanceof ObjectNode spec) {
            switch (raw.kind()) {
                case "Service" -> {
                    if (!"None".equals(spec.path("clusterIP").asText()))
                        spec.remove(List.of("clusterIP", "clusterIPs"));
                    spec.remove("ipFamilies");
                    omit(spec, "type", "ClusterIP");
                }
                case "PersistentVolumeClaim" -> spec.remove("volumeName");
                case "Route" -> {
                    if ("true".equals(annotations.path("openshift.io/host.generated").asText()))
                        spec.remove("host");
                    if (spec.get("tls") instanceof ObjectNode tls) {
                        if (annotations.has(CERT_REF)) tls.remove(List.of("certificate", "key"));
                        else if (tls.hasNonNull("key"))
                            warning.accept("Warnung: privater TLS-Schlüssel in " + raw.id());
                    }
                }
                case "Deployment", "CronJob" -> {
                    cleanTemplate(spec, raw.kind().equals("CronJob"));
                    doc.set(
                            "spec",
                            ordered(
                                    spec,
                                    "replicas serviceName strategy updateStrategy selector"
                                        + " template"));
                }
            }
        }
        if (raw.kind().equals("ConfigMap")) {
            for (String field : List.of("data", "binaryData"))
                if (doc.get(field) instanceof ObjectNode data) doc.set(field, ordered(data, ""));
        }
        return ordered(doc, "apiVersion kind metadata type immutable data binaryData spec");
    }

    private void omit(ObjectNode obj, String key, String value) {
        if (value.equals(obj.path(key).asText())) obj.remove(key);
    }

    private void cleanTemplate(ObjectNode spec, boolean cron) {
        if (cron) {
            var job = (ObjectNode) spec.required("jobTemplate");
            job.set("metadata", metadata(job.path("metadata")));
            spec = (ObjectNode) job.required("spec");
        }
        var tpl = (ObjectNode) spec.required("template");
        tpl.set("metadata", metadata(tpl.path("metadata")));
        var pod = (ObjectNode) tpl.required("spec");
        omit(pod, "dnsPolicy", "ClusterFirst");
        omit(pod, "schedulerName", "default-scheduler");
        omit(pod, "terminationGracePeriodSeconds", "30");
        omit(pod, "restartPolicy", "Always");
        if (pod.path("securityContext").isObject() && pod.path("securityContext").isEmpty())
            pod.remove("securityContext");
        if (pod.path("serviceAccount").equals(pod.path("serviceAccountName")))
            pod.remove("serviceAccount");
        for (String field : List.of("containers", "initContainers")) {
            if (!pod.hasNonNull(field)) continue;
            var containers = pod.withArray(field);
            for (int i = 0; i < containers.size(); i++) {
                var c = (ObjectNode) containers.get(i);
                omit(c, "terminationMessagePath", "/dev/termination-log");
                omit(c, "terminationMessagePolicy", "File");
                if (c.path("resources").isObject() && c.path("resources").isEmpty())
                    c.remove("resources");
                containers.set(
                        i,
                        ordered(
                                c,
                                "name image imagePullPolicy command args ports envFrom env"
                                    + " resources volumeMounts"));
            }
        }
        tpl.set(
                "spec",
                ordered(
                        pod,
                        "serviceAccountName securityContext imagePullSecrets initContainers"
                            + " containers volumes"));
    }
}
