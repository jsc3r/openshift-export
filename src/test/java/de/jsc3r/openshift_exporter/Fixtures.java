package de.jsc3r.openshift_exporter;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.jsc3r.openshift_exporter.entity.Resource;

public final class Fixtures {
    private static final YAMLMapper YAML = new YAMLMapper();

    private Fixtures() {}

    public static Resource resource(String kind, String name, String yaml) throws Exception {
        var doc = YAML.readValue(yaml, ObjectNode.class);
        doc.put("kind", kind);
        if (!doc.has("apiVersion")) doc.put("apiVersion", "v1");
        doc.withObject("/metadata").put("name", name);
        return new Resource(doc);
    }

    public static Resource deployment(String name) throws Exception {
        return resource(
                "Deployment",
                name,
                """
                apiVersion: apps/v1
                metadata:
                  resourceVersion: "1"
                spec:
                  template:
                    metadata:
                      labels: {app: %s}
                    spec:
                      restartPolicy: Always
                      containers:
                      - name: main
                        image: example:1
                        envFrom:
                        - configMapRef: {name: vars}
                        - secretRef: {name: password}
                      volumes:
                      - name: storage
                        persistentVolumeClaim: {claimName: data}
                """
                        .formatted(name));
    }
}
