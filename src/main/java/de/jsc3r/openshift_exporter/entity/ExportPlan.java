package de.jsc3r.openshift_exporter.entity;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

/** Relative Dateinamen mit YAML-Dokumenten und Sollzustand für den Kustomize-Abgleich. */
public record ExportPlan(Map<String, List<ObjectNode>> files, Map<String, ObjectNode> expected) {}
