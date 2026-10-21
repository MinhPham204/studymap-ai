# PostgreSQL used by Roadmap AI Service

AI and Profile share the PostgreSQL database `profile-db` in `memap-postgres`.
The SQL files describe different parts of that database:

| File | Objects |
| --- | --- |
| `profile-service/src/main/resources/db/postgres/profile-db.sql` | Profile's `public.users` and `public.invitation` |
| `ai-schema.sql` | All current tables, constraints and indexes in schema `ai`: `chat_sessions`, `chat_messages`, `vector_store` |
| `ai-chat-memory.sql` | Spring AI JDBC's `public.spring_ai_chat_memory`, outside schema `ai` |

Roadmap AI does not edit or execute Profile's SQL file. Its current settings use
Hibernate `ddl-auto: update` for JPA entities in schema `ai`, initialize the
PgVector store in schema `ai`, and initialize the JDBC chat-memory table through
Spring AI. Those mechanisms operate on database objects, not these SQL files.

These readable baselines were checked against `pg_dump --schema-only` from the
running database on 2026-10-22. They contain no user/chat/vector data or database
credentials. Additional `COMMENT ON` statements explain the structures for SQL
viewers. They are not automatically executed by Spring Boot, and they are not
incremental migrations for the existing populated database.

Use an empty destination database when running them. `ai-schema.sql` requires
PostgreSQL with the `vector` and `uuid-ossp` extensions available; it enables
them in `public`. The current vector column has **1536 dimensions** and a HNSW
cosine index. The index and foreign-key names match the inspected database.
No database-side cascade or new relationships were added.

The separate MongoDB file `../mongo/roadmap-ai-db.js` describes `roadmap-ai-db`
in `memap-mongo`. It does not describe the PostgreSQL tables above.
