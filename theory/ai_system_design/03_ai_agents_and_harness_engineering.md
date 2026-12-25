# 🧠 03 — AI Agent Loops, Harness Engineering & LLM Wiki

> **The Shift:** A single LLM call is a *stateless function*. An **AI Agent** is a `while` loop wrapped around an LLM with **Tools, Memory, and a Harness** that keeps it reliable, safe, and measurable in production.

---

## 📌 Table of Contents
1. [AI Agent Loop Architectures](#1-ai-agent-loop-architectures)
2. [Agent Memory Systems](#2-agent-memory-systems)
3. [Harness Engineering (The Secret Sauce of Reliable Agents)](#3-harness-engineering-the-secret-sauce-of-reliable-agents)
4. [LLM Wiki Architecture (Compiled Knowledge Base vs Stateless RAG)](#4-llm-wiki-architecture-compiled-knowledge-base-vs-stateless-rag)

---

## 1. AI Agent Loop Architectures

### 1.1 The ReAct Loop (Reason + Act + Observe)
```mermaid
flowchart LR
    Goal["User Goal"] --> Think["1. Reason (LLM Thought)"]
    Think -->|"Needs external info/action"| Act["2. Act (Emit Tool Call JSON)"]
    Act --> Exec["3. Harness Executes Tool (Sandbox)"]
    Exec --> Obs["4. Observe (Append Tool Output to Context)"]
    Obs --> Think
    Think -->|"Goal Complete or Max Steps"| Done["Final Answer"]
```

### 1.2 Other Production Agent Patterns
- **Plan-and-Execute:** Planner LLM creates a DAG/checklist of steps upfront → cheaper/faster Worker LLMs execute each step → Re-planner adjusts if a step fails.
- **Reflection / Critic Loop:** Generator produces code/answer → Critic (or compiler/unit tests!) grades it → Generator fixes errors iteratively.
- **Multi-Agent Orchestrator / Swarm:** Coordinator delegates isolated sub-tasks to specialized agents (`Researcher`, `Coder`, `Reviewer`) with separate context windows so no single context gets polluted.

### 1.3 Production Loop Guardrails (Preventing Runaway Costs)
- **Max Iterations Cap** (e.g., `max_steps = 15`)
- **Token & Dollar Budget Circuit Breaker** per task
- **Doom-Loop Detection:** Detect if the agent calls the exact same tool with identical arguments 3 times in a row → force strategy change or stop.

---

## 2. Agent Memory Systems

| Memory Type | Analogy | Implementation |
|---|---|---|
| **Working Memory** | CPU Registers / RAM | Current LLM **Context Window** (System Prompt + Messages + Tool Outputs). Requires **Compaction / Summarization** when near limit. |
| **Episodic Memory** | Past Experiences | Past task trajectories & outcomes stored in Vector/SQL DB (for few-shot recall). |
| **Semantic Memory** | Long-Term Facts | User preferences, project rules, or an **LLM Wiki** (structured knowledge). |

---

## 3. Harness Engineering (The Secret Sauce of Reliable Agents)

> **"The model is the engine; the Harness is the steering wheel, brakes, seatbelt, and telemetry."**  
> In production, upgrading your **Agent Harness** often improves real-world accuracy more than switching to a bigger LLM!

### Core Pillars of Harness Engineering:
1. **Context & Prompt Engineering Harness:**
   - Dynamic context assembly (inject only relevant repo rules, skills, and tool schemas).
   - Automatic **Context Compaction** when token usage crosses ~80%.
   - **KV-Cache Prefix Stability:** Keep static system instructions at the *top* of the prompt and dynamic timestamps/tool outputs at the *bottom* so LLM providers hit 90%+ prompt cache!
2. **Sandboxed Tool Execution:**
   - Run agent shell/code tools inside ephemeral **Docker / Firecracker microVMs / gVisor** with strict CPU, RAM, filesystem, and network egress policies.
   - **Human-in-the-Loop (HITL) Approval Gates** for destructive actions (`rm`, `git push`, DB writes, payments).
3. **Deterministic Validation & Guardrails:**
   - Schema validation (JSON Schema / Pydantic) on every tool call.
   - Input/Output guardrails (PII redaction, prompt-injection detection).
4. **Evaluation Harness (Evals & Regression Gates):**
   - **Golden Dataset:** 100+ real user tasks with expected outcomes.
   - **Trajectory Grading:** Don't just grade the final answer — grade *tool selection, number of steps, token cost, and safety*!
   - **LLM-as-a-Judge + Deterministic Assertions:** Unit tests / regex / AST checks where deterministic; calibrated Judge LLM rubrics for open-ended quality.

---

## 4. LLM Wiki Architecture (Compiled Knowledge Base vs Stateless RAG)

Popularized by Andrej Karpathy's **"LLM Wiki"** pattern, this solves a major limitation of standard RAG:

- **Problem with Traditional RAG:** Every time you ask a question, RAG searches raw, disconnected PDF/Markdown chunks from scratch. It **never learns, synthesizes, or resolves contradictions** across documents!
- **LLM Wiki Approach (Pre-Compiled Living Knowledge):**
  1. **Raw Sources (`/raw`):** Immutable incoming articles, papers, meeting notes.
  2. **LLM Compiler / Maintainer:** On every new document ingest, the LLM reads it, **updates existing entity/concept Markdown pages**, adds `[[wikilinks]]` cross-references, flags contradictions, and updates a master `index.md` + `log.md`.
  3. **Query Time:** The Agent reads `index.md` and traverses linked Markdown pages directly (or uses lightweight search) — getting **pre-synthesized, high-signal, zero-noise knowledge**!

```text
Traditional RAG:  Query ──▶ Search Raw Chunks ──▶ Re-synthesize every single time
LLM Wiki:         New Doc ──▶ LLM Compiles & Cross-Links Wiki ──▶ Query reads clean Wiki!
```
