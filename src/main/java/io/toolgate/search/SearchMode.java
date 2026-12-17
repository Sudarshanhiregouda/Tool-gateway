package io.toolgate.search;

public enum SearchMode {
    /** Postgres full-text search over name, description and parameter names. */
    KEYWORD,
    /** Cosine similarity between the query and tool embeddings (pgvector). */
    VECTOR,
    /** Reciprocal rank fusion of KEYWORD and VECTOR. */
    HYBRID;

    /** Reads "keyword", "vector" or "hybrid", with a message that lists the valid names. */
    public static SearchMode parse(String name) {
        for (SearchMode m : values()) {
            if (m.name().equalsIgnoreCase(name)) {
                return m;
            }
        }
        throw new IllegalArgumentException("Unknown mode '" + name + "'. Use keyword, vector or hybrid");
    }
}
