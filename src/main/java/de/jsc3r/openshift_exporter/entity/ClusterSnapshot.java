package de.jsc3r.openshift_exporter.entity;

import java.util.Map;
import java.util.Set;

public record ClusterSnapshot(Map<String, Resource> resources, Set<String> unreadable) {}
