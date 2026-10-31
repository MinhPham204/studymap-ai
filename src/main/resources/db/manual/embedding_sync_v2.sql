-- Manual, opt-in schema for CURRENT generations. Do not run against an existing
-- environment until rollout, backup, privileges and rollback are reviewed.
-- The vector extension must already be installed by the database administrator.
CREATE SCHEMA IF NOT EXISTS node_embedding_sync;

CREATE TABLE IF NOT EXISTS node_embedding_sync.roadmap_state (
    roadmap_id text PRIMARY KEY,
    target_revision bigint NOT NULL CHECK (target_revision >= 0),
    applied_revision bigint CHECK (applied_revision >= 0),
    fencing_token bigint NOT NULL DEFAULT 0 CHECK (fencing_token >= 0),
    lease_id uuid,
    lease_until timestamptz,
    CHECK ((lease_id IS NULL) = (lease_until IS NULL)),
    CHECK (applied_revision IS NULL OR applied_revision <= target_revision)
);

CREATE TABLE IF NOT EXISTS node_embedding_sync.generation (
    generation_id uuid PRIMARY KEY,
    roadmap_id text NOT NULL REFERENCES node_embedding_sync.roadmap_state(roadmap_id),
    source_revision bigint NOT NULL CHECK (source_revision >= 0),
    source_kind text NOT NULL DEFAULT 'CURRENT' CHECK (source_kind = 'CURRENT'),
    state text NOT NULL CHECK (state IN ('STAGING', 'COMPLETE', 'EMPTY')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (roadmap_id, generation_id)
);

CREATE TABLE IF NOT EXISTS node_embedding_sync.chunk (
    generation_id uuid NOT NULL REFERENCES node_embedding_sync.generation(generation_id),
    node_id text NOT NULL CHECK (node_id <> ''),
    ordinal integer NOT NULL CHECK (ordinal >= 0),
    canonical_revision text NOT NULL,
    text_content text NOT NULL CHECK (text_content <> ''),
    fingerprint char(64) NOT NULL,
    embedding vector NOT NULL,
    PRIMARY KEY (generation_id, node_id, ordinal)
);

-- A single head per roadmap. The composite FK forbids pointing across roadmaps;
-- only application transactions may promote a fully prepared generation.
CREATE TABLE IF NOT EXISTS node_embedding_sync.head (
    roadmap_id text PRIMARY KEY REFERENCES node_embedding_sync.roadmap_state(roadmap_id),
    generation_id uuid NOT NULL,
    FOREIGN KEY (roadmap_id, generation_id)
        REFERENCES node_embedding_sync.generation(roadmap_id, generation_id)
);
