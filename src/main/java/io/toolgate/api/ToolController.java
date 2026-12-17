package io.toolgate.api;

import io.toolgate.registry.ToolDefinition;
import io.toolgate.registry.ToolRegistryService;
import io.toolgate.search.SearchMode;
import io.toolgate.search.ToolHit;
import io.toolgate.search.ToolSearchService;
import jakarta.validation.Valid;
import io.toolgate.web.ApiKeyFilter;
import io.toolgate.web.ForbiddenException;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The registry API. The namespace is the tenant of the caller's API key, so a caller can only read,
 * write and clear its own tools.
 */
@RestController
@RequestMapping("/api")
public class ToolController {
    static final int MAX_TOOLS_PER_SERVER = 1_000;
    static final int MAX_QUERY_LENGTH = 1_000;

    private final ToolRegistryService registry;
    private final ToolSearchService search;

    public ToolController(ToolRegistryService registry, ToolSearchService search) {
        this.registry = registry;
        this.search = search;
    }

    public record SyncRequest(@NotNull @Size(max = MAX_TOOLS_PER_SERVER) List<@Valid ToolDefinition> tools) {
    }

    /** Mirrors one MCP server's tools/list into the registry. */
    @PutMapping("/servers/{server}/tools")
    public Map<String, Object> sync(@RequestAttribute(ApiKeyFilter.TENANT) String namespace,
                                    @PathVariable String server, @Valid @RequestBody SyncRequest body) {
        int n = registry.syncServer(namespace, server, body.tools());
        return Map.of("server", server, "tools", n, "namespaceTotal", registry.count(namespace));
    }

    @GetMapping("/servers")
    public List<Map<String, Object>> servers(@RequestAttribute(ApiKeyFilter.TENANT) String namespace) {
        return registry.servers(namespace);
    }

    /** The call an agent makes instead of loading every tool: returns a short list for its request. */
    @GetMapping("/tools/search")
    public Map<String, Object> search(
            @RequestAttribute(ApiKeyFilter.TENANT) String namespace,
            @RequestParam("q") String query,
            @RequestParam(value = "k", defaultValue = "10") int k,
            @RequestParam(value = "mode", defaultValue = "hybrid") String mode) {
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("q must be at most " + MAX_QUERY_LENGTH + " characters");
        }
        SearchMode searchMode = SearchMode.parse(mode);
        long start = System.nanoTime();
        List<ToolHit> hits = search.search(namespace, query, k, searchMode);
        double ms = (System.nanoTime() - start) / 1e6;
        return Map.of("query", query, "mode", searchMode.name().toLowerCase(Locale.ROOT), "tookMs", ms, "tools", hits);
    }

    /** Deletes every tool in the caller's own namespace. Any other namespace is refused. */
    @DeleteMapping("/namespaces/{namespace}")
    public Map<String, Object> clear(@RequestAttribute(ApiKeyFilter.TENANT) String tenant,
                                     @PathVariable String namespace) {
        if (!tenant.equals(namespace)) {
            throw new ForbiddenException("This API key can only clear namespace " + tenant);
        }
        return Map.of("namespace", namespace, "deleted", registry.clear(namespace));
    }
}
