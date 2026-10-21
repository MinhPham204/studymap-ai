-- AI SCHEMA / database profile-db / container memap-postgres
-- PostgreSQL 17; doi chieu pg_dump --schema-only --schema=ai ngay 2026-10-22.
-- Bao gom TOAN BO 3 bang, cot, PK, FK, CHECK va indexes cua schema ai hien tai.
-- Khong chua du lieu chat, vector embeddings, owner hay quyen truy cap.
-- Day la baseline de xem/khoi tao schema moi, khong phai migration.
-- KHONG chay lai tren database dang co schema ai.
-- File nay khong tu dong duoc Spring Boot thuc thi.
--
-- Nguon code: entity/chat/{BaseEntity,ChatSession,ChatMessage}.java,
-- enums/{EAIScope,EChatSessionStatus,EMessageRole}.java va Spring AI PgVectorStore.
--
-- Quan he: ai.chat_sessions (1) <-- session_id -- (N) ai.chat_messages.
-- ai.vector_store khong co FK toi chat_sessions/users trong database hien tai.
-- UUID chat session/message do Java sinh; khong co DB default cho hai bang nay.
-- UUID vector_store do public.uuid_generate_v4() sinh tai database.
-- BaseEntity.Instant -> TIMESTAMP(6) WITH TIME ZONE, KHAC LocalDateTime o Profile.
-- Enum cua AI luu String, KHAC ordinal SMALLINT cua Profile.
-- ORM cascade/orphanRemoval KHONG dong nghia FK co ON DELETE CASCADE.
--
-- Dieu kien: database dich da ton tai; server cai pgvector va uuid-ossp.
-- Extensions hien tai: vector 0.8.7, uuid-ossp 1.1 trong public.
-- Lenh khoi tao cho DATABASE DICH RONG, tu thu muc goc StudyMap:
-- Get-Content -Raw roadmap-ai-service/src/main/resources/db/postgres/ai-schema.sql | docker exec -i memap-postgres psql -U profile_user -d TEN_DATABASE_DICH -v ON_ERROR_STOP=1

BEGIN;

CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp" WITH SCHEMA public;
CREATE SCHEMA ai;

CREATE TABLE ai.chat_sessions (
    id             UUID NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP(6) WITH TIME ZONE,
    context_id     VARCHAR(255),
    scope          VARCHAR(255) NOT NULL,
    session_status VARCHAR(255) NOT NULL,
    title          VARCHAR(255),
    user_id        VARCHAR(255) NOT NULL,
    CONSTRAINT chat_sessions_pkey PRIMARY KEY (id),
    CONSTRAINT chat_sessions_scope_check
        CHECK (scope IN ('NODE', 'ROADMAP', 'LEARNING', 'GLOBAL')),
    CONSTRAINT chat_sessions_session_status_check
        CHECK (session_status IN ('ACTIVE', 'COMPLETED', 'ARCHIVED'))
);

CREATE TABLE ai.chat_messages (
    id          UUID NOT NULL,
    created_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP(6) WITH TIME ZONE,
    content     TEXT NOT NULL,
    role        VARCHAR(255) NOT NULL,
    token_count INTEGER,
    session_id  UUID NOT NULL,
    CONSTRAINT chat_messages_pkey PRIMARY KEY (id),
    CONSTRAINT chat_messages_role_check
        CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM')),
    CONSTRAINT fk3cpkdtwdxndrjhrx3gt9q5ux9
        FOREIGN KEY (session_id) REFERENCES ai.chat_sessions (id)
);

CREATE TABLE ai.vector_store (
    id        UUID DEFAULT public.uuid_generate_v4() NOT NULL,
    content   TEXT,
    metadata  JSON,
    embedding public.vector(1536),
    CONSTRAINT vector_store_pkey PRIMARY KEY (id)
);

-- Indexes thuc te, ngoai unique indexes tu cac PRIMARY KEY.
CREATE INDEX idx_chat_context ON ai.chat_sessions USING btree (context_id);
CREATE INDEX idx_chat_user ON ai.chat_sessions USING btree (user_id);
CREATE INDEX idx_message_session ON ai.chat_messages USING btree (session_id);
CREATE INDEX spring_ai_vector_index ON ai.vector_store
    USING hnsw (embedding public.vector_cosine_ops);

-- Chu thich bo sung de xem truc quan trong pgAdmin/DBeaver.
COMMENT ON SCHEMA ai IS 'Chat sessions, chat messages va vector store cua Roadmap AI Service.';
COMMENT ON TABLE ai.chat_sessions IS 'Phien chat; user_id tham chieu nguoi dung theo logic, khong co FK toi public.users.';
COMMENT ON COLUMN ai.chat_sessions.context_id IS 'ID ngu canh nhu roadmapId/nodeId; khong co SQL foreign key.';
COMMENT ON COLUMN ai.chat_sessions.scope IS 'EAIScope: NODE, ROADMAP, LEARNING, GLOBAL.';
COMMENT ON COLUMN ai.chat_sessions.session_status IS 'EChatSessionStatus: ACTIVE, COMPLETED, ARCHIVED.';
COMMENT ON TABLE ai.chat_messages IS 'Tin nhan thuoc chat_sessions; FK session_id, khong co ON DELETE CASCADE.';
COMMENT ON COLUMN ai.chat_messages.role IS 'EMessageRole: USER, ASSISTANT, SYSTEM.';
COMMENT ON TABLE ai.vector_store IS 'Spring AI PgVectorStore; vector embedding 1536 chieu.';
COMMENT ON COLUMN ai.vector_store.embedding IS 'vector(1536); HNSW cosine index spring_ai_vector_index.';
COMMENT ON COLUMN ai.vector_store.metadata IS 'JSON metadata linh hoat cua tai lieu, khong phai JSONB.';

COMMIT;
