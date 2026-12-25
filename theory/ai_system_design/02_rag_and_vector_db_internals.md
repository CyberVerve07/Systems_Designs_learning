# 🔍 02 — RAG & Vector Database Internal Working

> **Why RAG Exists:** LLMs have a static knowledge cutoff, hallucinate on private/enterprise data, and cannot fit 10M company documents into a prompt. **RAG** retrieves the exact top-$K$ relevant snippets at query time and grounds the LLM's answer.

---

## 📌 Table of Contents
1. [Production RAG Pipeline Architecture](#1-production-rag-pipeline-architecture)
2. [Chunking, Hybrid Search (BM25 + Dense) & Reranking](#2-chunking-hybrid-search-bm25--dense--reranking)
3. [Vector Database Internal Working](#3-vector-database-internal-working)
   - [Distance Metrics: Cosine vs Dot Product vs L2](#31-distance-metrics-cosine-vs-dot-vs-l2)
   - [HNSW (Hierarchical Navigable Small World) — Deep Dive](#32-hnsw-hierarchical-navigable-small-world--deep-dive)
   - [IVF-PQ (Inverted File + Product Quantization)](#33-ivf-pq-inverted-file--product-quantization)
   - [Metadata Pre-Filtering vs Post-Filtering](#34-metadata-pre-filtering-vs-post-filtering)

---

## 1. Production RAG Pipeline Architecture

```mermaid
flowchart LR
    Q["User Query"] --> QR["Query Rewriter / HyDE"]
    QR --> Dense["Dense Vector Search (HNSW)"]
    QR --> Sparse["Sparse Lexical Search (BM25)"]
    Dense --> RRF["Reciprocal Rank Fusion (RRF)"]
    Sparse --> RRF
    RRF -->|"Top 50 Candidates"| Rerank["Cross-Encoder Reranker"]
    Rerank -->|"Top 5 Chunks"| Pack["Context Packing + Citations"]
    Pack --> LLM["LLM Generation + Groundedness Check"]
```

---

## 2. Chunking, Hybrid Search (BM25 + Dense) & Reranking

1. **Chunking Strategies:**
   - **Fixed-size with Overlap** (e.g., 512 tokens, 10–15% overlap) — simple baseline.
   - **Recursive / Semantic / Document-Aware Chunking** — splits on Markdown headers, functions/classes (AST), or sentence embedding drops so context isn't cut mid-thought.
   - **Parent-Child Retrieval:** Index small child chunks (128 tokens) for sharp vector matching, but pass the larger parent chunk (1,024 tokens) to the LLM!
2. **Why Dense Vectors Alone Fail (Hybrid Search):**
   - Dense embeddings understand meaning (*"car"* ≈ *"automobile"*), but **fail on exact codes** (`ERR_CONNECTION_REFUSED`, SKU `XJ-9042`, function names).
   - **Hybrid Search** runs **Dense Vector + Sparse BM25** in parallel and merges scores with **Reciprocal Rank Fusion (RRF)**:
     $$\text{RRF}(d) = \sum_{r \in \text{rankers}} \frac{1}{k + \text{rank}_r(d)} \quad (k = 60)$$
3. **Two-Stage Retrieval (Bi-Encoder → Cross-Encoder):**
   - **Stage 1 (Bi-Encoder):** Fast ANN vector search retrieves Top 50 in ~10ms.
   - **Stage 2 (Cross-Encoder Reranker):** Feeds `(Query, Doc)` together through attention for high-accuracy scoring → picks Top 5.

---

## 3. Vector Database Internal Working

Scanning 100 Million 1536-dim `float32` vectors (`~600 GB`!) linearly (**Flat / Exact k-NN**) takes seconds. Vector DBs (Milvus, Qdrant, Pinecone, pgvector, Weaviate) use **ANN (Approximate Nearest Neighbor)** indexes for `< 10ms` recall.

### 3.1 Distance Metrics: Cosine vs Dot Product vs L2
- **Cosine Similarity:** Measures angle ($\cos\theta$), ignores vector magnitude.
- **Dot Product (Inner Product):** Fastest; **identical to Cosine when vectors are L2-normalized** (`||v|| = 1`, true for OpenAI/Cohere embeddings!).
- **Euclidean (L2):** Straight-line distance between points.

---

### 3.2 HNSW (Hierarchical Navigable Small World) — Deep Dive

HNSW is the **industry-standard in-memory ANN index** (used in Qdrant, pgvector, Weaviate, Milvus). Think of it as a **multi-layered Skip List of Proximity Graphs**:

```
Layer 2 (Express Highway — very few nodes, long-range jumps):
  [A] ──────────────────────────► [Z]
   │                               │
Layer 1 (Medium-range connections):▼
  [A] ────► [F] ────► [M] ────► [Z]
   │         │         │         │
Layer 0 (All vectors — dense local neighborhood):
  [A]─[B]─[C]─[F]─[G]─[M]─[N]─[Z] (Target!)
```

- **Search Algorithm:**
  1. Start at entry point on the **top sparse layer**.
  2. Greedily hop to whichever neighbor is closest to the query vector until a local minimum is reached.
  3. Drop down to the next layer and repeat — zooming in like a GPS (continent → city → street → house)!
- **Key Tuning Knobs:**
  - `M`: Max edges per node (higher `M` = better recall, more RAM).
  - `efConstruction`: Search width during index build.
  - `efSearch`: Search width at query time (tune accuracy vs latency dynamically!).
- **Complexity:** $O(\log N)$ search time, but **RAM-heavy** (graph edges + vectors live in memory).

---

### 3.3 IVF-PQ (Inverted File + Product Quantization)

When vectors don't fit in RAM, Vector DBs use **IVF-PQ**:
1. **IVF (Inverted File Index):** Runs $k$-means clustering to partition vectors into `nlist` Voronoi cells (buckets). At query time, only search the `nprobe` nearest buckets instead of the whole DB!
2. **PQ (Product Quantization — Compression):** Splits a 1536-dim vector into e.g. 96 sub-vectors of 16 dims, and replaces each sub-vector with a **1-byte centroid ID** (codebook of 256 centroids).
   - **Result:** Compresses a 6 KB `float32` vector down to **96 bytes (~64x memory reduction)** with ~90–95% recall!

---

### 3.4 Metadata Pre-Filtering vs Post-Filtering

Suppose a user queries: *"Find docs similar to X WHERE `tenant_id = 'acme' AND year = 2026`"*.
- **Post-Filtering (Broken):** Search HNSW for Top 10 → filter `tenant_id = 'acme'`. If only 1 of the 10 belongs to `acme`, you return 1 result instead of 10!
- **Pre-Filtering (Slow if naive):** Filter to `acme`'s 5,000 docs first → breaks HNSW graph connectivity!
- **Production Solution (Filtered HNSW / ACORN / Bitset Traversal):** During HNSW graph traversal, evaluate a **Roaring Bitmap** bitmask for `tenant_id = 'acme'` *inline* — still traversing non-matching nodes as bridges, but only adding matching nodes to the result heap!
