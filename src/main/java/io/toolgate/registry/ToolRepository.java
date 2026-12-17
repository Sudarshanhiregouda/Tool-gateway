package io.toolgate.registry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
public class ToolRepository {
    private static final String UPSERT = """
            INSERT INTO tool (namespace, server, name, description, input_schema, search_text, embedding)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, CAST(? AS vector))
            ON CONFLICT (namespace, server, name) DO UPDATE SET
              description = EXCLUDED.description,
              input_schema = EXCLUDED.input_schema,
              search_text = EXCLUDED.search_text,
              embedding = EXCLUDED.embedding,
              updated_at = now()
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ToolRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void upsertAll(String namespace, String server, List<ToolDefinition> tools, List<String> searchTexts,
                          List<float[]> embeddings) {
        List<Object[]> rows = new ArrayList<>(tools.size());
        for (int i = 0; i < tools.size(); i++) {
            ToolDefinition t = tools.get(i);
            rows.add(new Object[]{namespace, server, t.name(), t.description(), toJson(t), searchTexts.get(i),
                    PgVector.literal(embeddings.get(i))});
        }
        jdbc.batchUpdate(UPSERT, rows);
    }

    /** Removes tools of a server that are no longer in its list, so the registry mirrors tools/list. */
    public int deleteMissing(String namespace, String server, List<String> keepNames) {
        if (keepNames.isEmpty()) {
            return jdbc.update("DELETE FROM tool WHERE namespace = ? AND server = ?", namespace, server);
        }
        return jdbc.update("DELETE FROM tool WHERE namespace = ? AND server = ? AND NOT (name = ANY (?))",
                namespace, server, keepNames.toArray(new String[0]));
    }

    public int deleteNamespace(String namespace) {
        return jdbc.update("DELETE FROM tool WHERE namespace = ?", namespace);
    }

    public long count(String namespace) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM tool WHERE namespace = ?", Long.class, namespace);
        return n == null ? 0 : n;
    }

    public List<Map<String, Object>> serverCounts(String namespace) {
        return jdbc.queryForList("""
                SELECT server, count(*) AS tools FROM tool WHERE namespace = ?
                GROUP BY server ORDER BY server""", namespace);
    }

    private String toJson(ToolDefinition t) {
        try {
            return t.inputSchema() == null ? "{}" : json.writeValueAsString(t.inputSchema());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Bad inputSchema for tool " + t.name(), e);
        }
    }
}
