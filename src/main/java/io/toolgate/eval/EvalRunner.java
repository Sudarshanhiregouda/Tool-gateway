package io.toolgate.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.toolgate.registry.ToolDefinition;
import io.toolgate.registry.ToolRegistryService;
import io.toolgate.search.SearchMode;
import io.toolgate.search.ToolHit;
import io.toolgate.search.ToolSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Measures how often the right tool lands in the shortlist as the tool pool grows.
 *
 * <p>For each pool size N the catalog is shuffled and cut into pools of N tools, each loaded into its own
 * namespace. Every query is then searched only inside the pool that holds its correct tool, so all
 * tools serve as distractors exactly once per pool size. "all" means one pool with the whole catalog.
 *
 * <p>Run: java -jar toolgate.jar --spring.profiles.active=eval --eval.tools=tools.json
 * --eval.queries=queries.json [--eval.pools=10,50,100,all] [--eval.modes=keyword,vector,hybrid]
 * [--eval.seed=42] [--eval.out=results.json]
 */
@Component
@Profile("eval")
public class EvalRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);

    private final ToolRegistryService registry;
    private final ToolSearchService search;
    private final ObjectMapper json;

    public EvalRunner(ToolRegistryService registry, ToolSearchService search, ObjectMapper json) {
        this.registry = registry;
        this.search = search;
        this.json = json.copy().enable(SerializationFeature.INDENT_OUTPUT);
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path toolsFile = Path.of(required(args, "eval.tools"));
        Path queriesFile = Path.of(required(args, "eval.queries"));
        List<String> pools = List.of(optional(args, "eval.pools", "10,50,100,all").split(","));
        List<SearchMode> modes = new ArrayList<>();
        for (String m : optional(args, "eval.modes", "keyword,vector,hybrid").split(",")) {
            modes.add(SearchMode.valueOf(m.trim().toUpperCase(Locale.ROOT)));
        }
        long seed = Long.parseLong(optional(args, "eval.seed", "42"));
        Path out = Path.of(optional(args, "eval.out", "eval-results.json"));

        EvalData.Catalog catalog = json.readValue(toolsFile.toFile(), EvalData.Catalog.class);
        List<EvalData.Query> queries = json.readValue(queriesFile.toFile(), new TypeReference<>() {
        });
        List<Map<String, Object>> rows = evaluate(catalog, queries, pools, modes, seed);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("catalog", catalog.name());
        report.put("tools", flatten(catalog).size());
        report.put("queries", queries.size());
        report.put("seed", seed);
        report.put("results", rows);
        json.writeValue(out.toFile(), report);
        System.out.println(markdown(rows));
        log.info("Wrote {}", out.toAbsolutePath());
    }

    public List<Map<String, Object>> evaluate(EvalData.Catalog catalog, List<EvalData.Query> queries,
                                              List<String> pools, List<SearchMode> modes, long seed) {
        List<EvalData.CatalogTool> all = flatten(catalog);
        Set<String> known = new HashSet<>();
        all.forEach(t -> known.add(t.id()));
        for (EvalData.Query q : queries) {
            if (q.gold().stream().noneMatch(known::contains)) {
                throw new IllegalArgumentException("Query " + q.id() + " has no gold tool in the catalog");
            }
        }
        Map<String, float[]> embeddingCache = new HashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String poolSpec : pools) {
            int size = poolSpec.trim().equalsIgnoreCase("all") ? all.size() : Integer.parseInt(poolSpec.trim());
            size = Math.min(size, all.size());
            Map<String, String> poolOfTool = loadPools(all, size, seed, embeddingCache);
            Map<SearchMode, Metrics> byMode = new LinkedHashMap<>();
            modes.forEach(m -> byMode.put(m, new Metrics()));
            for (EvalData.Query q : queries) {
                String ns = q.gold().stream().filter(poolOfTool::containsKey).map(poolOfTool::get)
                        .findFirst().orElseThrow();
                Set<String> gold = new HashSet<>(q.gold());
                for (SearchMode mode : modes) {
                    long t0 = System.nanoTime();
                    List<ToolHit> hits = search.search(ns, q.query(), 10, mode);
                    double ms = (System.nanoTime() - t0) / 1e6;
                    byMode.get(mode).add(hits.stream().map(ToolHit::id).toList(), gold, ms);
                }
            }
            for (var e : byMode.entrySet()) {
                Metrics m = e.getValue();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("poolSize", size);
                row.put("mode", e.getKey().name().toLowerCase(Locale.ROOT));
                row.put("queries", m.queries());
                row.put("hitAt1", round(m.hitAt1()));
                row.put("hitAt5", round(m.hitAt5()));
                row.put("hitAt10", round(m.hitAt10()));
                row.put("mrr", round(m.mrr()));
                row.put("p50Ms", round(m.latencyPercentile(50)));
                row.put("p95Ms", round(m.latencyPercentile(95)));
                rows.add(row);
            }
            clearPools(poolOfTool);
            log.info("Pool size {} done", size);
        }
        return rows;
    }

    /** Loads the catalog into pools of {@code size}; returns tool id to namespace. */
    private Map<String, String> loadPools(List<EvalData.CatalogTool> all, int size, long seed,
                                          Map<String, float[]> cache) {
        List<EvalData.CatalogTool> shuffled = new ArrayList<>(all);
        Collections.shuffle(shuffled, new Random(seed + size));
        Map<String, String> poolOfTool = new HashMap<>();
        for (int start = 0, p = 0; start < shuffled.size(); start += size, p++) {
            String ns = "eval-" + size + "-" + p;
            registry.clear(ns);
            Map<String, List<ToolDefinition>> byServer = new LinkedHashMap<>();
            for (EvalData.CatalogTool t : shuffled.subList(start, Math.min(shuffled.size(), start + size))) {
                byServer.computeIfAbsent(t.server(), s -> new ArrayList<>()).add(t.tool());
                poolOfTool.put(t.id(), ns);
            }
            byServer.forEach((server, tools) -> registry.syncServer(ns, server, tools, cache));
        }
        return poolOfTool;
    }

    private void clearPools(Map<String, String> poolOfTool) {
        new HashSet<>(poolOfTool.values()).forEach(registry::clear);
    }

    static List<EvalData.CatalogTool> flatten(EvalData.Catalog catalog) {
        List<EvalData.CatalogTool> out = new ArrayList<>();
        for (EvalData.Server s : catalog.servers()) {
            for (ToolDefinition t : s.tools()) {
                out.add(new EvalData.CatalogTool(s.server(), t));
            }
        }
        return out;
    }

    static String markdown(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("| Pool size | Mode | Queries | Hit@1 | Hit@5 | Hit@10 | MRR | p50 ms | p95 ms |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|\n");
        for (Map<String, Object> r : rows) {
            sb.append(String.format(Locale.ROOT, "| %s | %s | %s | %.1f%% | %.1f%% | %.1f%% | %.3f | %.1f | %.1f |%n",
                    r.get("poolSize"), r.get("mode"), r.get("queries"),
                    100 * (double) r.get("hitAt1"), 100 * (double) r.get("hitAt5"),
                    100 * (double) r.get("hitAt10"), (double) r.get("mrr"),
                    (double) r.get("p50Ms"), (double) r.get("p95Ms")));
        }
        return sb.toString();
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String required(ApplicationArguments args, String name) {
        String v = optional(args, name, null);
        if (v == null) {
            throw new IllegalArgumentException("Missing --" + name);
        }
        return v;
    }

    private static String optional(ApplicationArguments args, String name, String fallback) {
        List<String> v = args.getOptionValues(name);
        return v == null || v.isEmpty() ? fallback : v.get(0);
    }
}
