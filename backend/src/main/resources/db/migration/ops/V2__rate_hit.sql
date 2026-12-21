-- Wave 1 (PLATFORM-130/133): shared rate-limit hits. ADDITIVE ONLY. Rollback: DROP TABLE ops.rate_hit.
CREATE TABLE ops.rate_hit (
  bucket  TEXT   NOT NULL,
  hit_key TEXT   NOT NULL,
  at_ms   BIGINT NOT NULL
);
CREATE INDEX rate_hit_key ON ops.rate_hit (bucket, hit_key, at_ms);
CREATE INDEX rate_hit_at ON ops.rate_hit (at_ms);
