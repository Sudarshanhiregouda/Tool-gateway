package io.toolgate.search;

public enum SearchMode {
    /** Postgres full-text search over name, description and parameter names. */
    KEYWORD,
    /** Cosine similarity between the query and tool embeddings (pgvector). */
    VECTOR,
    /** Reciprocal rank fusion of KEYWORD and VECTOR. */
    HYBRID
}
