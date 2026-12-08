# Roadmap AI Service

StudyMap's AI backend for roadmap generation, chat/RAG, quiz generation, and node summaries. HTTP **8085**, servlet context **`/ai`**. Current manifests: Java 21, Spring Boot **3.4.11**, Spring AI **1.1.0**, OpenAI, MongoDB, PostgreSQL/pgvector, Redis, RabbitMQ, gRPC client, and Tavily.

This README was checked against workspace source on 2026-10-22. Several names still mention n8n, but current roadmap generation runs an in-process asynchronous Java pipeline.

## Data stores

| Store | Current ownership |
| --- | --- |
| MongoDB `roadmap-ai-db` in `memap-mongo` | `roadmap_generation_jobs`, `job_steps`, `RoadMap`, `RoadMapCategory` |
| PostgreSQL `roadmap-ai-pg-db` in `memap-postgres`, schema `ai` | JPA `chat_sessions` / `chat_messages` and pgvector `vector_store` |
| PostgreSQL `roadmap-ai-pg-db`, schema `public` | Spring AI JDBC `spring_ai_chat_memory` |
| Redis database 0 | Job progress Pub/Sub and notification stream publishing |
| RabbitMQ | Node embedding ingestion and generation-event integration |

Chat history is not stored in the generation-job MongoDB database. Profile uses MongoDB `profile-db`; AI has independent PostgreSQL and MongoDB databases. The current vector definition uses 1536 dimensions and a cosine HNSW index.

Readable definitions: [roadmap-ai-db.js](src/main/resources/db/mongo/roadmap-ai-db.js), [ai-schema.sql](src/main/resources/db/postgres/ai-schema.sql), [ai-chat-memory.sql](src/main/resources/db/postgres/ai-chat-memory.sql), and [PostgreSQL notes](src/main/resources/db/postgres/README.md). These are schema documentation/baselines, not data backups or scripts automatically executed simply by residing under `resources/db`.

## Active HTTP API

Direct base: `http://localhost:8085/ai`; Gateway base: `http://localhost:8090/ai`. Append the relative paths below. The repeated `/ai/ai` for the main API is intentional in current controller/context configuration.

| Method | Relative path | Purpose |
| --- | --- | --- |
| POST | `/ai` | Scope/mode AI orchestration; ROADMAP/GENERATE returns HTTP 202 |
| POST | `/chat/sessions/query` | Find/create a scoped chat session for the current user |
| GET | `/jobs` | Current user's job history; `limit`, `page`, optional `status` |
| GET | `/jobs/{jobId}` | Owned job status |
| GET | `/jobs/{jobId}/stream` | Owned job SSE progress |
| POST | `/jobs/{jobId}/retry` | Retry generation |
| GET | `/jobs/{jobId}/steps` | List owned job steps |
| GET | `/jobs/{jobId}/steps/{stepId}` | Step details |
| POST | `/jobs/{jobId}/steps/{stepId}/retry` | Retry a step |
| POST | `/jobs/{jobId}/steps/{stepId}/acknowledge` | Acknowledge a step |
| POST | `/node/summary` | Summarize a node the caller may view; `originalContent` is plain text |
| GET | `/node/summary/{roadmapId}/{nodeId}` | Summary by path parameters, same permission |

### Access to roadmap content

Every request needs a verified token (see Configuration). Node tasks ask `roadmap-service` with the caller's own token before any credit is charged or model called; this service does not decide access from its MongoDB copy.

| Task | Roadmap Service source | Required access |
| --- | --- | --- |
| NODE/CHAT, node summary | `GET /api/roadmap/{roadmapId}/nodes/{nodeId}/chat-source` | Owner, `VIEW`, `EDIT`, or a `PUBLIC` roadmap |
| NODE/GENERATE | `GET /api/roadmap/{roadmapId}/nodes/{nodeId}/authoring-context` | Owner or `EDIT` |

Refusals are `403`, unknown roadmap/node `404`, an unavailable or invalid answer `503`. NODE/GENERATE returns the draft to the author only; it no longer publishes an ingest event. ROADMAP/QUIZ uses only `options.title` and reads no roadmap data.

`RoadmapGeneratorController.java` is fully commented out; its `/roadmap/generate` routes are not active. The old `/api/...`, `/sse`, and `/node/summarise` paths are not the current API.

Example generation request to **POST `/ai/ai`**:

```json
{
  "scope": "ROADMAP",
  "mode": "GENERATE",
  "options": {
    "topic": "Java Backend Developer",
    "description": "A beginner learning path",
    "maxNodes": 15
  }
}
```

The normal envelope uses `code` / `message` / **`result`**; the generation response nests job data within the AI response's `data` field. Node-summary controllers return their summary response directly, and SSE returns a stream. Check endpoint DTOs rather than assuming every response has the same shape.

## Generation and progress

- ROADMAP/GENERATE validates options, checks for an existing PROCESSING job, creates a job, and invokes the Java pipeline asynchronously.
- Ordered steps are **RESEARCH**, **STRUCTURE**, **LAYOUT**, **CONTENT_EXPANSION**, using Tavily research and OpenAI generation. Step data supports retry/resume.
- Java job statuses are **PENDING**, **PROCESSING**, **COMPLETED**, **FAILED**; `RUNNING` is not the current enum. Persistence/converter details are documented in the MongoDB definition.
- SSE uses Redis channel `job-progress:{jobId}`. It sends a catch-up progress event, live updates, and a terminal complete/failed event, with a 15-minute emitter timeout. Job ownership is checked before access.
- SSE accepts `?token=` for browser EventSource; otherwise send a bearer header. The current registry is keyed by job ID and stores one emitter/listener entry per job per instance, so it is not a general multiple-tab connection registry.
- `CallbackTimeoutWatchdog` uses `AI_CALLBACK_TIMEOUT_MINUTES` (YAML default 5) to identify stuck PROCESSING jobs. Its scheduling expression currently appends `000` to `ai.watchdog.interval-minutes`: the default `2` therefore yields **2,000 ms**, despite the variable's minutes name. Do not interpret that as a two-minute scan interval.
- `AI_RETRY_MAX_COUNT` defaults to 3. Per-user job checks are implemented using MongoDB queries; their existence does not establish a separate Redis lock or end-to-end exactly-once execution.

`N8nCallbackService` now handles pipeline results/progress inside Java. No active callback controller is present, even though security permits `/callback/**` and Compose still passes `N8N_*` settings. Root Compose does not run n8n, and current generation does not require an external n8n workflow to dispatch its steps.

## Chat, RAG, and integrations

- Spring AI chat uses OpenAI (`OPENAI_MODEL`, default `gpt-4o-mini`) and embeddings `text-embedding-3-small`; Groq, Gemini, and Pinecone are not the active configured providers.
- `ChatSessionServiceImpl` queries/creates user-and-context sessions in PostgreSQL. Spring AI's JDBC message memory is a separate table/mechanism.
- The current RAG advisor retrieves from pgvector filtered by `nodeId`, with topK 5 and similarity threshold 0.3. Enum-supported scopes/modes do not guarantee every declared combination has a completed handler.
- Node summaries and node drafting read from `roadmap-service` over REST with the caller's token (see Access to roadmap content); do not assume all reads use gRPC simply because a gRPC client exists.
- RabbitMQ node ingestion uses `ai.ingest.node.queue`. No endpoint in this service publishes to it any more; the listener stays until the embedding-sync cutover. Generation completion publishes an integration event; current Payment has no corresponding credit-consumption listener implementing the described future payment hook.
- Redis notification events use `notification_stream` and the AI notification event types consumed by Notification.

## Configuration

[application.yaml](src/main/resources/application.yaml) imports `optional:file:.env[.properties]` relative to the working directory.

| Variable | YAML default / requirement |
| --- | --- |
| `MONGODB_URL` | `mongodb://localhost:27017/roadmap-ai-db?directConnection=true` |
| `POSTGRES_URL` | `jdbc:postgresql://localhost:5433/roadmap-ai-pg-db` |
| `POSTGRES_USERNAME` | `profile_user` |
| `POSTGRES_PASSWORD` | Required |
| `POSTGRES_AI_SCHEMA`, `PGVECTOR_SCHEMA` | `ai`, `ai` |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6382` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | `localhost`, `5672` |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | Required placeholders |
| `OPENAI_API_KEY` | Required placeholder; valid credentials needed for model operations |
| `OPENAI_MODEL` | `gpt-4o-mini` |
| `TAVILY_API_KEY` | Required placeholder |
| `AI_CALLBACK_TIMEOUT_MINUTES` | `5` |
| `AI_WATCHDOG_INTERVAL_MINUTES` | `2`; see actual scheduling expression above |
| `AI_RETRY_MAX_COUNT` | `3` |
| `SPRING_BOOT_ADMIN_URL` | `http://localhost:8095` |
| `ROADMAP_AI_SERVICE_URL` | `http://localhost:8085/ai` |
| `KEYCLOAK_ISSUER_URI` | `http://localhost:8080/realms/tech_map`; must equal the gateway's issuer; empty stops startup |
| `KEYCLOAK_JWK_SET_URI` | `http://localhost:8080/realms/tech_map/protocol/openid-connect/certs`; must be reachable from this service; empty stops startup |

JPA uses `ddl-auto: update`, pgvector schema initialization is enabled, and Spring AI JDBC chat-memory initialization is `always`. Prepare PostgreSQL's AI schema/extensions for a fresh database as described in StudyMap; a new MongoDB URI does not create PostgreSQL structures.

The gRPC address is configured as `grpc.client.roadmap-service.address: static://roadmap-service:9083`. Override that property for a host-run AI process.

The service verifies each bearer token itself (RS256 signature against the realm keys, issuer, expiry, and required `exp`/`sub`), including the `?token=` used by job streams. Self-made tokens are rejected; use a real Keycloak token for manual tests. Root and standalone Compose publish `8085` on `127.0.0.1` only. Other services still using `TrustedGatewayJwtDecoder` are not covered by this.

## Run and inspect

From **StudyMap root**, after configuring credentials, initializing shared database prerequisites, and preparing Roadmap:

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build roadmap-ai-service
docker compose -f docker-compose.yml -f docker-compose.dev.yml logs --tail 100 roadmap-ai-service
```

Root Compose uses `mongodb:27017/roadmap-ai-db`, `memap-postgres:5432/roadmap-ai-pg-db`, `redis:6379`, and `rabbitmq:5672`. Follow the [StudyMap setup guide](https://github.com/MinhPham204/studymap-platform#readme).

[Standalone Compose](docker-compose.yml) joins external `studymap_memap-network` and expects infrastructure to exist. Unlike root Compose, its PostgreSQL URL is `host.docker.internal:5433/roadmap-ai-pg-db`; that address assumes a host/Docker setup providing it. Other broker/cache settings still come from `.env` and must be container-reachable.

With Java 21, from this repository directory and host-oriented environment settings:

```powershell
./mvnw.cmd spring-boot:run
./mvnw.cmd test
./mvnw.cmd package -DskipTests
```

On Unix use `./mvnw`. The current test suite contains only `AiserviceApplicationTests`, a full Spring context smoke test requiring appropriate configuration/infrastructure. It does not provide isolated provider, pipeline, retry, or ownership coverage. Dockerfile builds skip tests.

- [Health](http://localhost:8085/ai/actuator/health)
- [Swagger UI](http://localhost:8085/ai/swagger-ui.html)
- [OpenAPI JSON](http://localhost:8085/ai/v3/api-docs)

## StudyMap automation

[notify-studymap.yml](.github/workflows/notify-studymap.yml) sends `roadmap-ai-service-main-updated` on `main` pushes or manual runs when `STUDYMAP_DISPATCH_TOKEN` exists; otherwise it warns/skips. StudyMap's published updater tracks `main` on its default branch with 15-minute scheduled checks/manual runs.

[Roadmap AI main](https://github.com/MinhPham204/studymap-ai/tree/main) opens the branch directly; submodule entries open pinned commits.
