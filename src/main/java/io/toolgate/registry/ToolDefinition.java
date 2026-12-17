package io.toolgate.registry;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** One tool as an MCP server describes it in its tools/list response. */
public record ToolDefinition(
        @NotBlank @Size(max = 128) String name,
        @Size(max = 4000) String description,
        JsonNode inputSchema) {

    /** The text that gets embedded and indexed: name words plus description plus parameter names. */
    public String searchText(String server) {
        StringBuilder sb = new StringBuilder();
        sb.append(server.replace('_', ' ').replace('-', ' ')).append(' ');
        sb.append(name.replace('_', ' ').replace('-', ' ')).append(". ");
        if (description != null) {
            sb.append(description).append(' ');
        }
        if (inputSchema != null && inputSchema.has("properties")) {
            inputSchema.get("properties").fieldNames()
                    .forEachRemaining(p -> sb.append(p.replace('_', ' ')).append(' '));
        }
        return sb.toString().trim();
    }
}
