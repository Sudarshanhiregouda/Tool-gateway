CREATE EXTENSION IF NOT EXISTS vector;

-- One row per tool an MCP server exposes. A namespace isolates catalogs (a tenant, or an eval pool).
CREATE TABLE tool (
    id           BIGSERIAL PRIMARY KEY,
    namespace    VARCHAR(128) NOT NULL,
    server       VARCHAR(128) NOT NULL,
    name         VARCHAR(128) NOT NULL,
    description  TEXT,
    input_schema JSONB        NOT NULL DEFAULT '{}'::jsonb,
    search_text  TEXT         NOT NULL,
    search_tsv   TSVECTOR GENERATED ALWAYS AS (to_tsvector('english', search_text)) STORED,
    embedding    VECTOR(384)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_tool UNIQUE (namespace, server, name)
);

CREATE INDEX ix_tool_namespace ON tool (namespace);
CREATE INDEX ix_tool_search_tsv ON tool USING gin (search_tsv);
-- Vector search is an exact scan for now: a few thousand tools per namespace scan in milliseconds,
-- and an approximate index (HNSW) combined with a namespace filter can silently drop true matches.
