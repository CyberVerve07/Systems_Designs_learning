# 📚 System Design Concepts & Theory Notes

This directory contains comprehensive theoretical notes, deep-dives, architecture diagrams, and interview preparation materials covering foundational and advanced distributed system design.

---

## 📑 Contents & Roadmaps

### 🏢 Real-World Architecture Case Studies & AI Systems
- **[AI System Design Track (LLM, RAG, Vector DB, Agents, Harness, MCP, LLM Wiki)](./ai_system_design/README.md)**: Theory-only production deep dive covering LLM serving (KV cache, PagedAttention), Hybrid RAG + HNSW/IVF-PQ Vector DB internals, ReAct Agent loops, Harness Engineering, MCP, and LLM Wiki.
- **[Twitter / X Distributed Architecture](./twitter_x_system_design/README.md)**: End-to-end multi-region design covering ingestion, hybrid fan-out, microservices mesh, Kafka event streaming, and polyglot persistence. Includes HD architecture diagrams in [`./twitter_x_system_design/assets/`](./twitter_x_system_design/assets/).
- **[Social Engagement Engine (Likes, Comments & Dislikes Service)](./social_engagement_service/README.md)**: Hyper-scale architecture for Instagram, Twitter (X) & YouTube handling 1M+ writes/sec, distributed sharded counters, write-behind batching, 2-level comment threading, and anti-brigading/bot protection.
- **[Ticket Booking System (RedBus / BookMyShow Two-Phase Seat Reservation)](./ticket_booking_system/README.md)**: Avoiding HikariCP exhaustion via Redis `SET NX EX 420` fast-path lock + millisecond atomic conditional DB `UPDATE` + late-webhook refund handling.

### 🎯 Interview Preparation Masterclass
- **[100 Production E-Commerce System Design Interview Questions (3+ YOE)](./interview_prep/ecommerce_100_system_design_questions.md)**:
  - 100 in-depth production failure scenarios, latency spikes, Kafka consumer crashes, inventory overselling, payment idempotency, and distributed transactions.

---

## 🛠️ Topic-by-Topic Learning Notes

| Day | Topic | Theory Document | Practical Code |
|:---:|:---|:---|:---|
| **01** | **Servers & Load Balancers** | [`theory/load_balancer/load_balancer.md`](./load_balancer/load_balancer.md) | [`code/load_balancer/`](../code/load_balancer/) |
| **02** | **Caching Strategies & Redis Internals** | [`caching_strategies.md`](./caching/caching_strategies.md) · [`redis_system_design_deep_dive.md`](./caching/redis_system_design_deep_dive.md) | [`redis_cache_example/`](../code/caching/redis_cache_example/) · [`spring_boot_redis_example/`](../code/caching/spring_boot_redis_example/) |
| **03** | **Database Design, LLD Schema Patterns & Sharding** | [`database_design.md`](./database_design/database_design.md) · [`db_lld_schema_patterns.md`](./database_design/db_lld_schema_patterns.md) | [`code/database_design/sharding_example/`](../code/database_design/sharding_example/) |
| **04** | **API Gateway & Microservices** | [`theory/api_gateway_microservices/api_gateway_microservices.md`](./api_gateway_microservices/api_gateway_microservices.md) | [`code/api_gateway_microservices/api_gateway_example/`](../code/api_gateway_microservices/api_gateway_example/) |
| **05** | **Authentication & Authorization** | [`theory/authentication_authorization/authentication_authorization.md`](./authentication_authorization/authentication_authorization.md) | [`code/authentication_authorization/jwt_example/`](../code/authentication_authorization/jwt_example/) |
| **06** | **Rate Limiting & Throttling** | [`theory/rate_limiter/rate_limiter.md`](./rate_limiter/rate_limiter.md) | [`code/rate_limiter/rate_limiter_example/`](../code/rate_limiter/rate_limiter_example/) |
| **07** | **Message Queues & Event-Driven Architecture** | [`theory/message_queues/message_queues_deep_dive.md`](./message_queues/message_queues_deep_dive.md) | [`code/message_queues/message_broker_example/`](../code/message_queues/message_broker_example/) |
| **08** | **Distributed Unique ID Generator (Snowflake)** | [`theory/distributed_id_generator/distributed_id_generator.md`](./distributed_id_generator/distributed_id_generator.md) | [`code/distributed_id_generator/snowflake_example/`](../code/distributed_id_generator/snowflake_example/) |
| **09** | **Apache Kafka & Event Streaming** | [`theory/kafka/apache_kafka_basics.md`](./kafka/apache_kafka_basics.md) | [`basic_example/`](../code/kafka/basic_example/) · [`spring_boot_kafka_dlq/`](../code/kafka/spring_boot_kafka_dlq/) |
| **10** | **Notification System Architecture** | [`theory/notification_system/notification_system.md`](./notification_system/notification_system.md) | [`code/notification_system/`](../code/notification_system/) |
| **11** | **Microservices Patterns** (CQRS, Event Sourcing, Saga, Outbox, EDA, Circuit Breaker) | [`theory/microservices_patterns/`](./microservices_patterns/) · [`event_sourcing.md`](./microservices_patterns/event_sourcing.md) | [`code/microservices_patterns/`](../code/microservices_patterns/) · [`spring_boot_event_sourcing/`](../code/event_sourcing/spring_boot_event_sourcing/) |
| **12** | **Real-Time Video Conferencing (WebRTC, SFU, Mediasoup)** | [`theory/real_time_conferencing/real_time_conferencing_system_design.md`](./real_time_conferencing/real_time_conferencing_system_design.md) | [`code/real_time_conferencing/`](../code/real_time_conferencing/) |
| **13** | **Consistent Hashing & Virtual Nodes** | [`theory/consistent_hashing/consistent_hashing.md`](./consistent_hashing/consistent_hashing.md) | [`code/consistent_hashing/consistent_hashing_example/`](../code/consistent_hashing/consistent_hashing_example/) |
| **14** | **Distributed Locking, Fencing Tokens & Consensus** | [`theory/distributed_locking/distributed_locking.md`](./distributed_locking/distributed_locking.md) | [`code/distributed_locking/distributed_lock_example/`](../code/distributed_locking/distributed_lock_example/) |
| **15** | **Production Observability (Tracing, RED/USE, SLOs)** | [`theory/observability/observability_and_tracing.md`](./observability/observability_and_tracing.md) | [`code/observability/observability_example/`](../code/observability/observability_example/) |
