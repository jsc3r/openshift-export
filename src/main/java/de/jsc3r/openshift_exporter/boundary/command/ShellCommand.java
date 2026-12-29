package de.jsc3r.openshift_exporter.boundary.command;

import java.io.PrintWriter;
import java.util.List;

public interface ShellCommand {
    enum Result {
        CONTINUE,
        EXIT,
        USAGE
    }

    String name();

    String description();

    Result execute(List<String> args) throws InterruptedException;

    default List<String> aliases() {
        return List.of();
    }

    default String usage() {
        return name();
    }

    default String example() {
        return "";
    }

    default void help(PrintWriter out) {
        out.println("Aufruf: " + usage());
        out.println(description());
        if (!example().isEmpty()) out.println("Beispiel: " + example());
    }
}
