package de.jsc3r.openshift_exporter.boundary;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.*;

import de.jsc3r.openshift_exporter.entity.Resource;

import java.nio.file.*;
import java.util.*;

final class Documents {

    private Documents() {}

    static final ObjectMapper JSON = new ObjectMapper();

    static final ObjectMapper YAML =
            new ObjectMapper(
                    YAMLFactory.builder()
                            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                            .disable(YAMLGenerator.Feature.SPLIT_LINES)
                            .enable(YAMLGenerator.Feature.LITERAL_BLOCK_STYLE)
                            .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
                            .enable(YAMLGenerator.Feature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS)
                            .build());

    static void write(Path path, List<ObjectNode> docs) throws Exception {
        Files.createDirectories(path.getParent());
        try (var writer = Files.newBufferedWriter(path, StandardOpenOption.CREATE_NEW)) {
            boolean first = true;
            for (var doc : docs) {
                if (!first) writer.write("---\n");
                writer.write(YAML.writeValueAsString(doc));
                first = false;
            }
        }
    }

    static byte[] build(Path root) throws Exception {
        return Commands.run(List.of("kubectl", "kustomize", root.toString()), "kubectl kustomize");
    }

    static void verify(byte[] output, String project, Map<String, ObjectNode> expected)
            throws Exception {
        var missing = new TreeMap<>(expected);
        try (MappingIterator<ObjectNode> docs =
                YAML.readerFor(ObjectNode.class).readValues(output)) {
            while (docs.hasNextValue()) {
                var obj = docs.nextValue();
                String id = new Resource(obj).id();
                var ns = ((ObjectNode) obj.get("metadata")).remove("namespace");
                if (ns == null || !project.equals(ns.asText()) || !obj.equals(missing.remove(id)))
                    throw new IllegalStateException("Mismatch in Kustomize build for " + id);
            }
        }
        if (!missing.isEmpty())
            throw new IllegalStateException("Missing from build: " + missing.firstKey());
    }
}
