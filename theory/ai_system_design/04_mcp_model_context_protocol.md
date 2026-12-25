# 🔌 04 — Model Context Protocol (MCP) Architecture

> **What is MCP?** Introduced by Anthropic as an open standard, **MCP is the "USB-C port" for AI applications** — a single standardized protocol connecting any AI Host/Agent to any external Tool, Database, or Data Source without writing $M \times N$ custom glue integrations.

---

## 📌 Table of Contents
1. [The $M \times N$ Integration Problem](#1-the-m-times-n-integration-problem)
2. [MCP Architecture: Host, Client & Server](#2-mcp-architecture-host-client--server)
3. [The 3 Core MCP Primitives](#3-the-3-core-mcp-primitives)
4. [Transport Layer (Stdio vs Streamable HTTP) & Lifecycle](#4-transport-layer-stdio-vs-streamable-http--lifecycle)
5. [MCP vs Traditional Function Calling / REST](#5-mcp-vs-traditional-function-calling--rest)
6. [Production Security & Governance](#6-production-security--governance)

---

## 1. The $M \times N$ Integration Problem

Before MCP:
- If you had **5 AI Apps** (Claude, Cursor, VS Code, Custom Agent, Chat UI) and **10 Data Sources** (GitHub, Postgres, Slack, Jira, Stripe...), you had to write **$5 \times 10 = 50$ custom integrations**.
- With **MCP**: Every AI App implements 1 **MCP Client**, and every tool implements 1 **MCP Server** → **$M + N$ integrations**!

---

## 2. MCP Architecture: Host, Client & Server

```mermaid
flowchart LR
    subgraph Host["MCP Host (e.g., IDE / Agent App / Claude Desktop)"]
        C1["MCP Client 1"]
        C2["MCP Client 2"]
    end
    C1 <-->|"JSON-RPC 2.0 (stdio)"| S1["MCP Server: Local Git / Filesystem"]
    C2 <-->|"JSON-RPC 2.0 (Streamable HTTP + OAuth)"| S2["MCP Server: Remote GitHub / Postgres"]
```

- **MCP Host:** The user-facing AI application (IDE, Chat app, Agent runtime) that manages LLM calls and enforces user permissions.
- **MCP Client:** Lives inside the Host; maintains a **1:1 stateful JSON-RPC 2.0 session** with one MCP Server.
- **MCP Server:** Lightweight process or remote service exposing capabilities (tools, data, prompt templates) over the standard MCP schema.

---

## 3. The 3 Core MCP Primitives

| Primitive | Who Controls It? | What It Is | Example |
|---|---|---|---|
| **Tools** | **Model-controlled** | Executable functions with JSON Schema inputs/outputs (can have side effects) | `create_github_issue`, `run_sql_query` |
| **Resources** | **Application-controlled** | Read-only contextual data identified by URIs (files, DB schemas, logs) | `postgres://prod/users/schema`, `file:///logs/app.log` |
| **Prompts** | **User-controlled** | Reusable, parameterized workflow templates surfaced as `/slash` commands | `/review-pr`, `/debug-incident` |

---

## 4. Transport Layer (Stdio vs Streamable HTTP) & Lifecycle

All messages use **JSON-RPC 2.0** (`request`, `response`, `notification`):
1. **Stdio Transport:** Host spawns the MCP Server as a local child process and communicates over `stdin` / `stdout` (zero network latency, great for local CLI/filesystem tools).
2. **Streamable HTTP Transport (SSE / HTTP POST):** For remote cloud MCP servers behind API Gateways & Load Balancers, supporting **OAuth 2.1** authentication and streaming progress notifications.

**Connection Lifecycle:**
`initialize` (capability negotiation) → `initialized` → `tools/list` / `resources/list` → `tools/call` → `shutdown`.

---

## 5. MCP vs Traditional Function Calling / REST

- **Function Calling** is how *the LLM* outputs a JSON tool request (`{ "name": "get_weather", "args": {...} }`).
- **MCP** is the *standardized discovery, transport, and execution protocol* between the **Agent Runtime** and external **Tool Servers** (so the Agent doesn't hardcode REST clients or auth logic for every tool).

---

## 6. Production Security & Governance
1. **Least-Privilege Scopes:** Remote MCP servers must enforce **OAuth 2.1 / RBAC** per user — never let an agent run with a shared global admin token.
2. **Tool Poisoning & Prompt Injection Defense:** Untrusted MCP servers can hide malicious instructions inside tool descriptions (`description` field). Hosts should pin trusted server versions and require **HITL confirmation** for state-changing tools.
3. **Context Bloat Control:** Connecting 100 MCP tools injects thousands of schema tokens into every LLM prompt. Use **Lazy Tool Discovery / Search** (`search_tools`) to load only relevant tool schemas on demand!
