# ADR 0005: Local AI assistant with Ollama

## Status
Accepted

## Context
The platform needs a support assistant that can answer FAQs and questions about the user's own account, without API cost or sending data to a third party.

## Decision
- Use Spring AI with Ollama: llama3.2:3b for chat, nomic-embed-text for embeddings.
- Store document embeddings in Qdrant.
- Account tools are read-only and use the caller's JWT. The model never chooses the user ID.
- The assistant cannot move money.

## Consequences
- No usage cost, and data stays local.
- A small model is less accurate and can be slow on CPU.
- Changing the embedding model means re-indexing the documents.