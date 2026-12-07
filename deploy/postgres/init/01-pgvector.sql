-- Runs once, on first start of an empty data volume. pgvector backs the AI retrieval (RAG) store planned in platform.ai.
CREATE EXTENSION IF NOT EXISTS vector;
