package de.jsc3r.openshift_exporter.boundary.command;

import java.util.List;

@FunctionalInterface
public interface OcExecutor {
    boolean invoke(List<String> command) throws InterruptedException;
}
