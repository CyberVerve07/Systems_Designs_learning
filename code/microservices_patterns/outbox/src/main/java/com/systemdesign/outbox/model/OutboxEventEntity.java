package com.systemdesign.outbox.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "outbox_events")
public class OutboxEventEntity {

    @Id
    private String eventId;
    private String aggregateId;
    private String eventType;
    @Lob
    private String payload;
    private String status; // PENDING, PUBLISHED
    private Instant createdAt;
    private Instant publishedAt;

    public OutboxEventEntity() {
    }

    public OutboxEventEntity(String eventId, String aggregateId, String eventType,
                             String payload, String status, Instant createdAt) {
        this.eventId = eventId;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getEventId() { return eventId; }
    public String getAggregateId() { return aggregateId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
}
