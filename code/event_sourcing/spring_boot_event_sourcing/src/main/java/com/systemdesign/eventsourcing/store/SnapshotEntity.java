package com.systemdesign.eventsourcing.store;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "aggregate_snapshots")
public class SnapshotEntity {

    @Id
    private String aggregateId;

    @Column(nullable = false)
    private String ownerName;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private Instant updatedAt;

    public SnapshotEntity() {
    }

    public SnapshotEntity(String aggregateId, String ownerName, BigDecimal balance, long version, Instant updatedAt) {
        this.aggregateId = aggregateId;
        this.ownerName = ownerName;
        this.balance = balance;
        this.version = version;
        this.updatedAt = updatedAt;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public long getVersion() {
        return version;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
