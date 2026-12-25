# ⚡ 01 — LLM Inference & Serving System Design

> **Core Challenge:** Unlike traditional stateless web APIs (where 1 request = 10ms CPU), LLM inference is **memory-bandwidth bound, stateful per-request (KV Cache), and auto-regressive** (generating 1 token at a time).

---

## 📌 Table of Contents
1. [Two Phases of LLM Inference: Prefill vs Decode](#1-two-phases-of-llm-inference-prefill-vs-decode)
2. [KV Cache & PagedAttention (vLLM)](#2-kv-cache--pagedattention-vllm)
3. [Continuous Batching (Iteration-Level Scheduling)](#3-continuous-batching-iteration-level-scheduling)
4. [Latency & Cost Optimization Techniques](#4-latency--cost-optimization-techniques)
5. [AI Gateway: Token Rate Limiting & Semantic Caching](#5-ai-gateway-token-rate-limiting--semantic-caching)

---

## 1. Two Phases of LLM Inference: Prefill vs Decode

| Phase | What Happens | Bottleneck | Key Metric |
|---|---|---|---|
| **1. Prefill** | Processes the entire input prompt in **parallel** to compute initial Keys/Values and output the 1st token. | **Compute-bound** (GPU Tensor Cores / FLOPs) | **TTFT** (Time To First Token) |
| **2. Decode** | Generates output tokens **one-by-one** auto-regressively; each step reads the entire model weights + KV Cache from GPU HBM. | **Memory-Bandwidth bound** (HBM GB/s) | **TPOT** (Time Per Output Token) / ITL |

> **Production Pattern — Prefill/Decode Disaggregation:** High-scale clusters run **Prefill GPUs** and **Decode GPUs** separately so a huge 100K-token prompt prefill doesn't stall real-time token streaming for other users!

---

## 2. KV Cache & PagedAttention (vLLM)

During Decode, recomputing Attention $(K, V)$ matrices for all previous tokens at every step would be $O(N^2)$. Instead, we cache them in GPU VRAM (**KV Cache**), turning each step into $O(N)$ memory reads.

- **Problem with Naive KV Cache:** Pre-allocating contiguous VRAM for `max_seq_len` (e.g., 32K tokens) wastes **60–80% of GPU memory** due to internal fragmentation.
- **Solution — PagedAttention (vLLM):** Inspired by OS Virtual Memory paging! Splits each request's KV Cache into fixed-size **KV Blocks** (e.g., 16 tokens/block) stored non-contiguously in VRAM, mapped via a **Block Table**.
  - Enables **Copy-on-Write prefix sharing** (1,000 users sharing the same system prompt share the same physical KV blocks!).

---

## 3. Continuous Batching (Iteration-Level Scheduling)

```
Static Batching (Wasteful):
Req 1: [T1][T2][EOS] ──idle──idle──idle──┐ (GPU waits for longest request!)
Req 2: [T1][T2][T3][T4][T5][T6][EOS] ────┘

Continuous Batching (vLLM / TGI / TensorRT-LLM):
Req 1: [T1][T2][EOS] -> Req 3 slots in IMMEDIATELY at next token step!
Req 2: [T1][T2][T3][T4][T5][T6][EOS]
```

Instead of waiting for the entire batch to finish, the scheduler checks **after every single token generation step** and injects new waiting requests into freed slots. Increases GPU throughput by **10x–20x**.

---

## 4. Latency & Cost Optimization Techniques

1. **Speculative Decoding:** A tiny **Draft Model** (e.g., 1B params) guesses 5 tokens ahead; the **Target Model** (70B params) verifies all 5 tokens in **1 parallel forward pass**. Zero quality loss, 2x–3x faster decode!
2. **Quantization (FP16 → INT8 / FP8 / AWQ INT4):** Cuts VRAM footprint by 2x–4x and boosts memory-bandwidth-bound decode speed proportionally.
3. **Model Routing (Cascading):** Route simple queries (*"Summarize this"*) to a small fast model (`Flash` / `Haiku`), and complex reasoning to a frontier model.

---

## 5. AI Gateway: Token Rate Limiting & Semantic Caching

- **Token-Based Rate Limiting (TPM / RPM):** Limiting by `requests/min` fails when one user sends 100K tokens and another sends 50. AI Gateways use a **Token Bucket** charged by `prompt_tokens + max_tokens` (estimated upfront, reconciled after stream ends).
- **Semantic Caching:** Embed incoming query → search Redis/Vector DB for similarity $> 0.95$. If *"What is Kafka?"* and *"Explain Apache Kafka"* mean the same thing, return the cached LLM answer in **15ms at \$0 cost**!
- **Streaming Transport:** **SSE (Server-Sent Events)** over HTTP/2 is preferred over WebSockets for unidirectional LLM token streaming (`text/event-stream`).
