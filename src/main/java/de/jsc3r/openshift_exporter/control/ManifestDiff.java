package de.jsc3r.openshift_exporter.control;

import com.fasterxml.jackson.databind.JsonNode;

import de.jsc3r.openshift_exporter.entity.*;

import java.util.*;

public final class ManifestDiff {
    private final ManifestCleaner cleaner = new ManifestCleaner(_ -> {});

    public DiffReport compare(Map<String, Resource> desired, ClusterSnapshot snapshot) {
        var changed = new TreeMap<String, List<String>>();
        var missing = new TreeSet<String>();
        var unknown = new TreeSet<>(snapshot.unreadable());
        var additional = new TreeSet<>(snapshot.resources().keySet());
        additional.removeAll(desired.keySet());
        var secrets = new SecretPolicy(List.copyOf(desired.values()));
        int equal = 0;
        for (var entry : desired.entrySet()) {
            String id = entry.getKey();
            if (unknown.contains(id)) continue;
            Resource live = snapshot.resources().get(id);
            if (live == null) {
                missing.add(id);
                continue;
            }
            Resource local = entry.getValue();
            JsonNode actual;
            if (local.kind().equals("Secret")) {
                try {
                    actual = secrets.bundle(live);
                } catch (Exception invalidBundle) {
                    changed.put(id, List.of("/data (kein gültiges CA-Bundle)"));
                    continue;
                }
            } else {
                actual = cleaner.clean(live);
            }
            var paths = new ArrayList<String>();
            differences(local.body(), actual, "", paths);
            if (live.meta().hasNonNull("deletionTimestamp"))
                paths.add("/metadata/deletionTimestamp");
            if (paths.isEmpty()) equal++;
            else changed.put(id, paths);
        }
        return new DiffReport(equal, changed, missing, additional, unknown);
    }

    // Nur JSON-Pointer ausgeben. Werte können Passwörter oder private Schlüssel enthalten.
    private void differences(JsonNode local, JsonNode live, String path, List<String> paths) {
        if (local.equals(live)) return;
        if (local.isObject() && live.isObject()) {
            var keys = new TreeSet<String>();
            local.fieldNames().forEachRemaining(keys::add);
            live.fieldNames().forEachRemaining(keys::add);
            for (String key : keys) {
                String segment =
                        key.replace("~", "~0").replace("/", "~1").replaceAll("\\p{Cntrl}", "?");
                differences(local.path(key), live.path(key), path + "/" + segment, paths);
            }
        } else if (local.isArray() && live.isArray()) {
            for (int i = 0; i < Math.max(local.size(), live.size()); i++)
                differences(local.path(i), live.path(i), path + "/" + i, paths);
        } else {
            paths.add(path);
        }
    }
}
