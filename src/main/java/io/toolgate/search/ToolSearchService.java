package io.toolgate.search;

import io.toolgate.embedding.Embedder;
import io.toolgate.registry.PgVector;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ToolSearchService {
    /** How many candidates each ranker contributes before fusion. */
    static final int FUSION_DEPTH = 50;
    /** The usual reciprocal rank fusion constant. */
    static final int RRF_K = 60;
    public static final int MAX_K = 100;

    private static final RowMapper<ToolHit> HIT = (rs, i) -> new ToolHit(
            rs.getString("server"), rs.getString("name"), rs.getString("description"), rs.getDouble("score"));

    private final JdbcTemplate jdbc;
    private final Embedder embedder;

    public ToolSearchService(JdbcTemplate jdbc, Embedder embedder) {
        this.jdbc = jdbc;
        this.embedder = embedder;
    }

    public List<ToolHit> search(String namespace, String query, int k, SearchMode mode) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        if (k < 1 || k > MAX_K) {
            throw new IllegalArgumentException("k must be between 1 and " + MAX_K);
        }
        return switch (mode) {
            case KEYWORD -> keyword(namespace, query, k);
            case VECTOR -> vector(namespace, query, k);
            case HYBRID -> hybrid(namespace, query, k);
        };
    }

    List<ToolHit> keyword(String namespace, String query, int k) {
        String tsq = KeywordQuery.orQuery(query);
        if (tsq.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT server, name, description,
                       ts_rank(search_tsv, to_tsquery('english', ?), 1) AS score
                FROM tool
                WHERE namespace = ? AND search_tsv @@ to_tsquery('english', ?)
                ORDER BY score DESC, server, name
                LIMIT ?""", HIT, tsq, namespace, tsq, k);
    }

    List<ToolHit> vector(String namespace, String query, int k) {
        String v = PgVector.literal(embedder.embed(query));
        return jdbc.query("""
                SELECT server, name, description,
                       1 - (embedding <=> CAST(? AS vector)) AS score
                FROM tool
                WHERE namespace = ?
                ORDER BY embedding <=> CAST(? AS vector), server, name
                LIMIT ?""", HIT, v, namespace, v, k);
    }

    List<ToolHit> hybrid(String namespace, String query, int k) {
        return fuse(List.of(keyword(namespace, query, FUSION_DEPTH), vector(namespace, query, FUSION_DEPTH)), k);
    }

    /** Reciprocal rank fusion: each list adds 1 / (RRF_K + rank) to a tool's score. */
    static List<ToolHit> fuse(List<List<ToolHit>> lists, int k) {
        Map<String, Double> scores = new HashMap<>();
        Map<String, ToolHit> first = new LinkedHashMap<>();
        for (List<ToolHit> list : lists) {
            for (int rank = 0; rank < list.size(); rank++) {
                ToolHit h = list.get(rank);
                scores.merge(h.id(), 1.0 / (RRF_K + rank + 1), Double::sum);
                first.putIfAbsent(h.id(), h);
            }
        }
        List<ToolHit> out = new ArrayList<>();
        for (ToolHit h : first.values()) {
            out.add(new ToolHit(h.server(), h.name(), h.description(), scores.get(h.id())));
        }
        out.sort(Comparator.comparingDouble(ToolHit::score).reversed().thenComparing(ToolHit::id));
        return out.subList(0, Math.min(k, out.size()));
    }
}
