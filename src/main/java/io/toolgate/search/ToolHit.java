package io.toolgate.search;

/** One tool in a shortlist. {@code score} is mode-specific and only comparable within one result list. */
public record ToolHit(String server, String name, String description, double score) {
    public String id() {
        return server + "/" + name;
    }
}
