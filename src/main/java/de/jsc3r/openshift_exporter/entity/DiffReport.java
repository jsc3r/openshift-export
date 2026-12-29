package de.jsc3r.openshift_exporter.entity;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record DiffReport(
        int equal,
        Map<String, List<String>> changed,
        Set<String> missing,
        Set<String> additional,
        Set<String> unreadable) {
    public int exitCode() {
        if (!unreadable.isEmpty()) return 2;
        return changed.isEmpty() && missing.isEmpty() && additional.isEmpty() ? 0 : 1;
    }
}
