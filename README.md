# Toolgate

A tool search gateway for AI agents that use MCP servers. Instead of loading every tool definition into the model's prompt, the agent asks Toolgate for the few tools that fit the current request.

Built with Java 21, Spring Boot 3, PostgreSQL with pgvector, and a local MiniLM embedding model (no paid API calls).

## The problem

Agents get worse at picking the right tool as the number of connected tools grows, and every tool definition loaded into the prompt costs tokens on every turn.

- **HumanMCP** ([arXiv 2602.23367](https://arxiv.org/abs/2602.23367)): top-1 tool selection falls from 98% with 10 tools to 88% with 100, and from 87.4% with 500 tools to 65% with 2,000.
- **RAG-MCP** ([arXiv 2505.03275](https://arxiv.org/abs/2505.03275)): retrieving tool descriptions before the model call cut prompt tokens by more than half and raised selection accuracy on their benchmark.
- **Scalable LLM Agent Tool Access in the Cloud** ([arXiv 2607.15593](https://arxiv.org/abs/2607.15593)): tools that depend on each other (call A to get the id that B needs) remain an open problem for retrieval.

Toolgate is the retrieval step as a service: a registry that mirrors each MCP server's `tools/list`, and a search endpoint that returns a short list for a natural-language request.

## How it works

```
 MCP servers ──tools/list──▶ PUT /api/servers/{server}/tools ──▶ embed + index ──▶ Postgres (pgvector + full text)
                                                                                        │
 Agent ──"open a bug for the login crash"──▶ GET /api/tools/search?q=...&k=5 ◀──────────┘
                                             keyword (ts_rank) + vector (cosine), fused with RRF
```

- **Registry sync.** `PUT` replaces one server's tool list in a single transaction: new tools are added, changed ones updated, removed ones deleted. Names are validated and duplicates rejected.
- **Namespaces.** Every call carries an `X-API-Key` header, and each key is one namespace, so each tenant or agent sees and changes only its own tools.
- **Three search modes.** `keyword` (Postgres full text, OR query ranked by `ts_rank`), `vector` (MiniLM-L6-v2 embeddings, cosine distance in pgvector), and `hybrid` (reciprocal rank fusion of both, the default).
- **Evaluation harness.** A Spring profile that loads a tool catalog into pools of a given size and reports Hit@1/5/10, MRR and latency per mode.

## Results

Measured on the dev set in [`datasets/devset`](datasets/devset): 400 tools across 78 servers in 18 categories, and 395 requests written in three styles (precise, casual, indirect). 79 requests name no product ("file a ticket in the issue tracker"), so any product's matching tool counts as correct. The set is generated from templates by [`build_devset.py`](datasets/devset/build_devset.py), so it is easier and more regular than real traffic. It is a regression benchmark for this project, not a replacement for HumanMCP, whose data is not public.

| Tools in pool | Mode | Hit@1 | Hit@5 | Hit@10 | MRR | p50 ms |
|---|---|---|---|---|---|---|
| 10 | keyword | 85.6% | 91.6% | 91.6% | 0.885 | 0.4 |
| 10 | vector | 91.1% | 99.5% | 100.0% | 0.951 | 3.6 |
| 10 | hybrid | 90.4% | 99.8% | 100.0% | 0.948 | 4.0 |
| 100 | keyword | 66.3% | 88.4% | 91.1% | 0.753 | 0.4 |
| 100 | vector | 71.4% | 93.2% | 96.5% | 0.809 | 3.8 |
| 100 | hybrid | 72.7% | 94.7% | 98.2% | 0.821 | 4.1 |
| 400 | keyword | 51.7% | 80.8% | 87.9% | 0.629 | 0.6 |
| 400 | vector | 56.2% | 85.3% | 91.9% | 0.688 | 4.1 |
| 400 | hybrid | **59.0%** | **87.6%** | **93.9%** | **0.708** | 4.8 |

Full table with the 50-tool pool and p95: [`results/devset-2026-12-17.json`](results/devset-2026-12-17.json).

What this shows:

- The same curve the papers report: top-1 accuracy drops by about a third as the pool grows from 10 to 400 tools, for every method.
- Hybrid is the best method at scale. At 400 tools it puts the right tool in the top 10 for 93.9% of requests, so an agent that loads 10 tools instead of 400 keeps nearly all of its accuracy at 2.5% of the prompt size.
- Top-1 is the weak spot (59%). Of the 162 hybrid top-1 misses at 400 tools, 128 (79%) picked the right product but the wrong tool, for example `get_issue` instead of `search_issues` for "find anything in GitHub mentioning the redis outage". Another 9 picked the right tool in the wrong product. That is the case for a reranking step.
- Abbreviations hurt: "gh" for GitHub carries no signal for either method, and "what's still open on gh for the mobile team?" went to Microsoft Teams. A per-server alias list is a cheap fix.

Latency was measured on a shared cloud VM and varies between runs (one earlier run of the same build showed hybrid p50 of 42 ms at 400 tools). Postgres itself runs the 400-row vector scan in about 0.5 ms; most of the time is embedding the query on the CPU.

## Run it

```bash
export APP_API_KEYS="team-a:$(openssl rand -hex 24)"   # namespace:key pairs, comma separated
export KEY="${APP_API_KEYS#team-a:}"
docker compose up --build
```

Then register a server's tools and search:

```bash
curl -X PUT localhost:8080/api/servers/slack/tools \
  -H "X-API-Key: $KEY" -H 'Content-Type: application/json' \
  -d '{"tools":[
        {"name":"send_message","description":"Send a message to a Slack channel.",
         "inputSchema":{"type":"object","properties":{"channel":{},"text":{}}}},
        {"name":"set_status","description":"Set the user'"'"'s Slack status."}]}'

curl -H "X-API-Key: $KEY" 'localhost:8080/api/tools/search?q=post+a+note+in+the+deploys+channel&k=3'
```

```json
{"query":"post a note in the deploys channel","mode":"hybrid","tookMs":4.7,
 "tools":[{"server":"slack","name":"send_message","description":"Send a message to a Slack channel.","score":0.0328},
          {"server":"slack","name":"set_status","description":"Set the user's Slack status.","score":0.0161}]}
```

| Endpoint | What it does |
|---|---|
| `PUT /api/servers/{server}/tools` | Replace one MCP server's tools with the given list (up to 1,000) |
| `GET /api/servers` | Servers and tool counts in the caller's namespace |
| `GET /api/tools/search?q=&k=10&mode=hybrid` | Top k tools for a request (`keyword`, `vector` or `hybrid`) |
| `DELETE /api/namespaces/{namespace}` | Remove every tool in the caller's own namespace (403 for any other) |

## Security and errors

- **API keys.** Every call except `/actuator/health` and `/actuator/info` needs an `X-API-Key` header. Keys come from `APP_API_KEYS` as `namespace:key` pairs; the service refuses to start without one. Only SHA-256 hashes are kept in memory and comparison is constant time.
- **Isolation.** The namespace is taken from the key, never from the request, so one tenant cannot read, overwrite or delete another's tools.
- **Limits.** Bodies over `APP_MAX_REQUEST_SIZE` (default 4 MB) get 413, declared or chunked. A sync takes at most 1,000 tools, a query at most 1,000 characters, `k` at most 100. Embedding runs before the database transaction opens, so a large sync does not hold a connection or locks while the model works.
- **Errors.** Every error is an RFC 9457 problem response. Validation errors list every bad field; unexpected errors are logged with an id and answered with a generic 500.

## Reproduce the benchmark

Needs Java 21, Maven, and Postgres 16 with pgvector (`docker compose up db`).

```bash
python3 datasets/devset/build_devset.py
mvn -B -DskipTests package
java -jar target/toolgate-0.1.0.jar --spring.profiles.active=eval \
  --eval.tools=datasets/devset/tools.json --eval.queries=datasets/devset/queries.json \
  --eval.pools=10,50,100,all --eval.out=results/my-run.json
```

## Tests

```bash
mvn -B verify
```

Unit tests cover query building, rank fusion and metrics. Integration tests (`*IT`) run against a real Postgres with pgvector: registry sync, namespace isolation, each search mode, the REST API and the evaluation runner. CI runs both on every push with a pgvector service container.

## Roadmap

1. **Reranking** of the top 20 with a cross-encoder, to lift Hit@1.
2. **Tool dependencies**: return the tools a chosen tool needs first (the open problem in 2607.15593).
3. **Gateway features** from enterprise agent platforms: per-namespace auth, rate limits and quotas, an audit log of which tools each agent saw, and OpenTelemetry traces.
4. **MCP endpoint**: expose search itself as an MCP tool, so any MCP client can use Toolgate without code changes.
5. **End-to-end accuracy**: measure whether the model picks the right tool from the returned list, not just whether it is in the list.
6. **Larger benchmarks**: MCP-Zero's tool catalog ([arXiv 2506.01056](https://arxiv.org/abs/2506.01056)) with real server descriptions.

## References

- HumanMCP: [arXiv 2602.23367](https://arxiv.org/abs/2602.23367)
- RAG-MCP: [arXiv 2505.03275](https://arxiv.org/abs/2505.03275)
- MCP-Zero: [arXiv 2506.01056](https://arxiv.org/abs/2506.01056)
- Scalable LLM Agent Tool Access in the Cloud: [arXiv 2607.15593](https://arxiv.org/abs/2607.15593)
- Reciprocal rank fusion: Cormack, Clarke and Buettcher, SIGIR 2009
