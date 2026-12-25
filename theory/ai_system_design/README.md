# 🤖 AI System Design — Production Architecture & Theory

> **Theory-Only Deep Dive:** How modern AI systems (**ChatGPT, Claude, Cursor, Perplexity, Enterprise RAG & Autonomous Agents**) are architected at scale — from **GPU KV-Cache & Vector DB internals** to **Agent Loops, Harness Engineering, MCP, and LLM Wikis**.

---

## 🗺️ End-to-End Production AI Architecture

```mermaid
flowchart TB
    User["User / Client (SSE Token Streaming)"] --> GW["AI Gateway (Token Rate Limit, Semantic Cache, Guardrails)"]
    GW --> Agent["Agent Runtime & Harness (ReAct Loop, Sandboxes, Budget Guards)"]
    Agent --> MCP["MCP Clients (JSON-RPC 2.0)"]
    MCP --> Tools["MCP Servers (DB, GitHub, Browser, Slack, FileSystem)"]
    Agent --> RAG["RAG Orchestrator (Query Rewrite -> Hybrid Search -> Rerank)"]
    RAG --> VecDB["Vector DB (HNSW / IVF-PQ) + BM25 Index"]
    Agent --> Wiki["LLM Wiki (Compiled Markdown Knowledge Graph)"]
    Agent --> Serve["LLM Inference Cluster (Prefill/Decode, vLLM PagedAttention, Continuous Batching)"]
    Agent -.-> Eval["Eval & Observability Harness (TraceId, LLM-as-a-Judge, Golden Sets)"]
```

---

## 📚 Modules in This Track

| # | Topic | Key Concepts Covered | Link |
|---|---|---|---|
| **01** | **LLM Inference & Serving** | Prefill vs Decode, KV Cache, PagedAttention (vLLM), Continuous Batching, Speculative Decoding, Quantization, Semantic Caching | [01_llm_inference_and_serving.md](./01_llm_inference_and_serving.md) |
| **02** | **RAG & Vector DB Internals** | Chunking, Hybrid Search (BM25 + Dense + RRF), Cross-Encoder Reranking, **HNSW**, **IVF-PQ**, Cosine vs Dot vs L2, Pre/Post-Filtering | [02_rag_and_vector_db_internals.md](./02_rag_and_vector_db_internals.md) |
| **03** | **AI Agents, Harness Engineering & LLM Wiki** | ReAct, Plan-and-Execute, Reflection, Multi-Agent, **Harness Engineering** (Sandboxes, Evals, Trajectory Grading), **LLM Wiki** | [03_ai_agents_and_harness_engineering.md](./03_ai_agents_and_harness_engineering.md) |
| **04** | **Model Context Protocol (MCP)** | Host / Client / Server, JSON-RPC 2.0, **Tools / Resources / Prompts**, Stdio vs Streamable HTTP, Security | [04_mcp_model_context_protocol.md](./04_mcp_model_context_protocol.md) |
