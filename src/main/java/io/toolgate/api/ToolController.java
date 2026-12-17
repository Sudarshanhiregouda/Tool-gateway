package io.toolgate.api;

import io.toolgate.registry.ToolDefinition;
import io.toolgate.registry.ToolRegistryService;
import io.toolgate.search.SearchMode;
import io.toolgate.search.ToolHit;
import io.toolgate.search.ToolSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ToolController {
    private static final String NS = "X-Toolgate-Namespace";

    private final ToolRegistryService registry;
    private final ToolSearchService search;

    public ToolController(ToolRegistryService registry, ToolSearchService search) {
        this.registry = registry;
        this.search = search;
    }

    public record SyncRequest(@NotNull List<@Valid ToolDefinition> tools) {
    }

    /** Mirrors one MCP server's tools/list into the registry. */
    @PutMapping("/servers/{server}/tools")
    public Map<String, Object> sync(@RequestHeader(value = NS, defaultValue = ToolRegistryService.DEFAULT_NAMESPACE)
                                    String namespace,
                                    @PathVariable String server, @Valid @RequestBody SyncRequest body) {
        int n = registry.syncServer(namespace, server, body.tools());
        return Map.of("server", server, "tools", n, "namespaceTotal", registry.count(namespace));
    }

    @GetMapping("/servers")
    public List<Map<String, Object>> servers(
            @RequestHeader(value = NS, defaultValue = ToolRegistryService.DEFAULT_NAMESPACE) String namespace) {
        return registry.servers(namespace);
    }

    /** The call an agent makes instead of loading every tool: returns a short list for its request. */
    @GetMapping("/tools/search")
    public Map<String, Object> search(
            @RequestHeader(value = NS, defaultValue = ToolRegistryService.DEFAULT_NAMESPACE) String namespace,
            @RequestParam("q") String query,
            @RequestParam(value = "k", defaultValue = "10") int k,
            @RequestParam(value = "mode", defaultValue = "hybrid") String mode) {
        long start = System.nanoTime();
        List<ToolHit> hits = search.search(namespace, query, k, SearchMode.valueOf(mode.toUpperCase(Locale.ROOT)));
        double ms = (System.nanoTime() - start) / 1e6;
        return Map.of("query", query, "mode", mode.toLowerCase(Locale.ROOT), "tookMs", ms, "tools", hits);
    }

    @DeleteMapping("/namespaces/{namespace}")
    public Map<String, Object> clear(@PathVariable String namespace) {
        return Map.of("namespace", namespace, "deleted", registry.clear(namespace));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
