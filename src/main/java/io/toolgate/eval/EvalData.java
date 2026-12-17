package io.toolgate.eval;

import io.toolgate.registry.ToolDefinition;

import java.util.List;

/** File formats read by the evaluation runner. */
public final class EvalData {
    private EvalData() {
    }

    public record Catalog(String name, List<Server> servers) {
    }

    public record Server(String server, List<ToolDefinition> tools) {
    }

    /** A user request and the tool ids ("server/name") that correctly answer it; any of them counts. */
    public record Query(String id, String query, List<String> gold, String style) {
    }

    public record CatalogTool(String server, ToolDefinition tool) {
        public String id() {
            return server + "/" + tool.name();
        }
    }
}
