package io.toolgate.registry;

import io.toolgate.embedding.Embedder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

@Service
public class ToolRegistryService {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,128}");

    private final ToolRepository repository;
    private final Embedder embedder;
    private final TransactionTemplate tx;

    public ToolRegistryService(ToolRepository repository, Embedder embedder, PlatformTransactionManager txManager) {
        this.repository = repository;
        this.embedder = embedder;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Replaces the tool list of one MCP server: new and changed tools are written, tools the server no
     * longer lists are removed. Returns how many tools the server now has.
     */
    public int syncServer(String namespace, String server, List<ToolDefinition> tools) {
        return syncServer(namespace, server, tools, null);
    }

    /**
     * Same as {@link #syncServer(String, String, List)}, reusing embeddings from {@code cache} when given.
     * Embedding runs before the transaction opens, so a large server does not hold a database
     * connection and row locks while the model works; only the writes are transactional.
     */
    public int syncServer(String namespace, String server, List<ToolDefinition> tools,
                          Map<String, float[]> cache) {
        requireSafe("namespace", namespace);
        requireSafe("server", server);
        Set<String> seen = new HashSet<>();
        for (ToolDefinition t : tools) {
            requireSafe("tool name", t.name());
            if (!seen.add(t.name())) {
                throw new IllegalArgumentException("Duplicate tool name in one server: " + t.name());
            }
        }
        List<String> texts = tools.stream().map(t -> t.searchText(server)).toList();
        List<float[]> vectors = cache == null ? embedder.embedAll(texts) : cached(texts, cache);
        tx.executeWithoutResult(status -> {
            repository.upsertAll(namespace, server, tools, texts, vectors);
            repository.deleteMissing(namespace, server, tools.stream().map(ToolDefinition::name).toList());
        });
        return tools.size();
    }

    public long count(String namespace) {
        return repository.count(namespace);
    }

    public List<Map<String, Object>> servers(String namespace) {
        return repository.serverCounts(namespace);
    }

    public int clear(String namespace) {
        requireSafe("namespace", namespace);
        return repository.deleteNamespace(namespace);
    }

    private List<float[]> cached(List<String> texts, Map<String, float[]> cache) {
        List<String> missing = texts.stream().filter(t -> !cache.containsKey(t)).distinct().toList();
        if (!missing.isEmpty()) {
            List<float[]> fresh = embedder.embedAll(missing);
            Map<String, float[]> add = new HashMap<>();
            for (int i = 0; i < missing.size(); i++) {
                add.put(missing.get(i), fresh.get(i));
            }
            cache.putAll(add);
        }
        return texts.stream().map((Function<String, float[]>) cache::get).toList();
    }

    static void requireSafe(String what, String value) {
        if (value == null || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(what + " must be 1-128 letters, digits, '_', '-' or '.'");
        }
    }
}
