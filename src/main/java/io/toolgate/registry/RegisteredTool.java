package io.toolgate.registry;

/** A tool stored in the registry. {@code id()} is "server/name", unique inside a namespace. */
public record RegisteredTool(String namespace, String server, String name, String description) {
    public String id() {
        return server + "/" + name;
    }
}
