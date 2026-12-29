package de.jsc3r.openshift_exporter.entity;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

/** Relative file names with YAML documents and the expected state for Kustomize verification. */
public record ExportPlan(Map<String, List<ObjectNode>> files, Map<String, ObjectNode> expected) {}
