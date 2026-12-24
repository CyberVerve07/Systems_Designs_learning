package com.systemdesign.eventsourcing.store;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "event_store",
        uniqueConstraints = @UniqueConstraint(name = "uq_aggregate_version", columnNames = {"aggregateId", "version"}),
        indexes = @Index(name = "idx_aggregate_version", columnList = "aggregateId, version")
)
public class EventEntity {

    @Id
    private String eventId;

    @Column(nullable = false)
    private String aggregateId;

    @Column(nullable = false)
    private String aggregateType;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private String eventType;

    @Lob
    @Column(nullable = false)
    private String payload;

    @Column(nullable = false)
    private Instant occurredAt;

    public EventEntity() {
    }

    public EventEntity(String eventId, String aggregateId, String aggregateType,
                       long version, String eventType, String payload, Instant occurredAt) {
        this.eventId = eventId;
        this.aggregateId = aggregateId;
        this.aggregateType = aggregateType;
        this.version = version;
        this.eventType = eventType;
        this.payload = payload;
        this.occurredAt = occurredAt;
    }

    public String getEventId() {
        return eventId;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public long getVersion() {
        return version;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
