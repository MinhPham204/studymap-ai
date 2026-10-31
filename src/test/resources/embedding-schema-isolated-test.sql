-- Only for the empty disposable database embedding_isolated_test.
DO $guard$
BEGIN
    IF current_database() <> 'embedding_isolated_test' THEN
        RAISE EXCEPTION 'Refusing to run outside embedding_isolated_test';
    END IF;
END
$guard$;
CREATE TABLE public.test_chat_history (id integer PRIMARY KEY);
CREATE TABLE public.test_legacy_vectors (id integer PRIMARY KEY, scope text);
INSERT INTO public.test_chat_history VALUES (1);
INSERT INTO public.test_legacy_vectors VALUES (1, 'UNKNOWN'), (2, 'PUBLISHED');

INSERT INTO node_embedding_sync.roadmap_state(roadmap_id, target_revision) VALUES ('r1', 1), ('r2', 1);
INSERT INTO node_embedding_sync.generation(generation_id, roadmap_id, source_revision, state)
VALUES ('11111111-1111-4111-8111-111111111111', 'r1', 1, 'COMPLETE');
INSERT INTO node_embedding_sync.chunk(generation_id, node_id, ordinal, canonical_revision, text_content, fingerprint, embedding)
VALUES ('11111111-1111-4111-8111-111111111111', 'n', 0, 'current-r1:test', 'test', repeat('a', 64), '[0.1,0.2]'::vector);
INSERT INTO node_embedding_sync.head(roadmap_id, generation_id) VALUES ('r1', '11111111-1111-4111-8111-111111111111');

DO $test$
BEGIN
    IF (SELECT count(*) FROM public.test_chat_history) <> 1 OR (SELECT count(*) FROM public.test_legacy_vectors) <> 2 THEN
        RAISE EXCEPTION 'Legacy rows changed';
    END IF;
    IF (SELECT vector_dims(embedding) FROM node_embedding_sync.chunk LIMIT 1) <> 2 THEN
        RAISE EXCEPTION 'Unexpected vector dimensions';
    END IF;
    BEGIN
        INSERT INTO node_embedding_sync.head(roadmap_id, generation_id) VALUES ('r2', '11111111-1111-4111-8111-111111111111');
        RAISE EXCEPTION 'Cross-roadmap head was incorrectly accepted';
    EXCEPTION WHEN foreign_key_violation THEN NULL;
    END;
    BEGIN
        INSERT INTO node_embedding_sync.roadmap_state(roadmap_id, target_revision) VALUES ('invalid', -1);
        RAISE EXCEPTION 'Negative revision was incorrectly accepted';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
END
$test$;
