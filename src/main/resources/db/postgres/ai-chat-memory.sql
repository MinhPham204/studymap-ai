-- SPRING AI JDBC CHAT MEMORY -- nam o schema PUBLIC, khong nam trong schema ai.
-- Database profile-db / PostgreSQL 17 / doi chieu schema thuc te 2026-10-22.
-- app dung ChatMemoryRepository trong AIConfig.java; Spring AI quan ly bang nay.
-- Khong phai bang public.users/invitation cua Profile Service.
-- File chi co cau truc, khong co noi dung tin nhan/du lieu nguoi dung.
-- Baseline cho database chua co bang nay; khong phai migration, khong tu chay.
--
-- Bang hien tai KHONG co primary key, UUID id hay FK toi ai.chat_sessions.
-- conversation_id la String, khong ep PostgreSQL UUID.
-- Cot timestamp la WITHOUT TIME ZONE, khac timestamp WITH TIME ZONE cua JPA ai.
-- Lenh cho DATABASE DICH chua co bang nay:
-- Get-Content -Raw roadmap-ai-service/src/main/resources/db/postgres/ai-chat-memory.sql | docker exec -i memap-postgres psql -U profile_user -d TEN_DATABASE_DICH -v ON_ERROR_STOP=1

BEGIN;

CREATE TABLE public.spring_ai_chat_memory (
    conversation_id VARCHAR(36) NOT NULL,
    content         TEXT NOT NULL,
    type            VARCHAR(10) NOT NULL,
    "timestamp"     TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT spring_ai_chat_memory_type_check
        CHECK (type IN ('USER', 'ASSISTANT', 'SYSTEM', 'TOOL'))
);

CREATE INDEX spring_ai_chat_memory_conversation_id_timestamp_idx
    ON public.spring_ai_chat_memory USING btree (conversation_id, "timestamp");

COMMENT ON TABLE public.spring_ai_chat_memory IS 'Spring AI JDBC chat memory; khac JPA ai.chat_messages.';
COMMENT ON COLUMN public.spring_ai_chat_memory.conversation_id IS 'ID hoi thoai dang VARCHAR(36); khong co FK.';
COMMENT ON COLUMN public.spring_ai_chat_memory.type IS 'USER, ASSISTANT, SYSTEM, TOOL.';

COMMIT;
