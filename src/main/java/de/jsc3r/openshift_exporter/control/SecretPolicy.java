package de.jsc3r.openshift_exporter.control;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.jsc3r.openshift_exporter.entity.Resource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.regex.Pattern;

final class SecretPolicy {

    private static final Pattern CERTIFICATE =
            Pattern.compile(
                    "-----BEGIN CERTIFICATE-----([A-Za-z0-9+/=\\s]+?)-----END CERTIFICATE-----");

    private final Set<String> generated = new HashSet<>();

    private final Set<String> bundles = new HashSet<>();

    SecretPolicy(List<Resource> input) {
        for (var r : input) {
            switch (r.kind()) {
                case "VaultConnection" -> bundles.add(r.spec().path("caCertSecretRef").asText());
                case "VaultStaticSecret" ->
                        generated.add(r.spec().at("/destination/name").asText());
                case "Certificate" -> generated.add(r.spec().path("secretName").asText());
            }
        }
    }

    boolean isBundle(Resource r) {
        return bundles.contains(r.name());
    }

    boolean needsTemplate(Resource r) {
        return !generated.contains(r.name())
                && !r.name().contains("-dockercfg-")
                && !r.name().startsWith("sh.helm.release.v1.")
                && !r.meta().path("annotations").has("cert-manager.io/certificate-name")
                && !Set.of("kubernetes.io/service-account-token", "bootstrap.kubernetes.io/token")
                        .contains(r.body().path("type").asText());
    }

    private ObjectNode secret(Resource r) {
        var doc =
                JsonNodeFactory.instance.objectNode().put("apiVersion", "v1").put("kind", "Secret");
        doc.putObject("metadata").put("name", r.name());
        return doc.put("type", r.body().path("type").asText("Opaque"));
    }

    ObjectNode template(Resource r) {
        var doc = secret(r);
        var placeholders = doc.putObject("stringData");
        r.body().path("data").properties().stream()
                .map(Map.Entry::getKey)
                .sorted()
                .forEach(key -> placeholders.put(key, "REPLACE_ME"));
        return doc;
    }

    ObjectNode bundle(Resource r) throws Exception {
        var raw = r.body();
        var field = raw.has("data") ? raw.path("data") : raw.path("stringData");
        if (!"Opaque".equals(raw.path("type").asText("Opaque"))
                || raw.has("data") && raw.has("stringData")
                || field.size() != 1
                || !field.path("ca.crt").isTextual())
            throw new IllegalStateException("CA-Secret darf nur ca.crt enthalten.");
        var value = field.get("ca.crt").asText();
        byte[] bytes =
                raw.has("data")
                        ? Base64.getDecoder().decode(value)
                        : value.getBytes(StandardCharsets.UTF_8);
        var matcher = CERTIFICATE.matcher(new String(bytes, StandardCharsets.US_ASCII));
        if (!matcher.find() || !matcher.replaceAll("").isBlank())
            throw new IllegalStateException("Kein reines PEM-Zertifikatsbundle.");
        matcher.reset();
        var factory = CertificateFactory.getInstance("X.509");
        while (matcher.find()) {
            var der = Base64.getMimeDecoder().decode(matcher.group(1));
            var cert = factory.generateCertificate(new ByteArrayInputStream(der));
            if (!Arrays.equals(der, cert.getEncoded()))
                throw new IllegalStateException("Ungültiges Zertifikat.");
        }
        var doc = secret(r);
        String sync = "argocd.argoproj.io/sync-options";
        if ("SkipDryRunOnMissingResource=true"
                .equals(r.meta().path("annotations").path(sync).asText()))
            ((ObjectNode) doc.get("metadata"))
                    .putObject("annotations")
                    .put(sync, "SkipDryRunOnMissingResource=true");
        doc.putObject("data").put("ca.crt", Base64.getEncoder().encodeToString(bytes));
        return doc;
    }
}
