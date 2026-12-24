package com.systemdesign.eventsourcing.projection;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * CQRS Read Model (Projection) for instant balance queries without replaying events.
 */
@Entity
@Table(name = "account_summary_view")
public class AccountSummaryEntity {

    @Id
    private String accountId;

    @Column(nullable = false)
    private String ownerName;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private Instant lastUpdatedAt;

    public AccountSummaryEntity() {
    }

    public AccountSummaryEntity(String accountId, String ownerName, BigDecimal balance, long version, Instant lastUpdatedAt) {
        this.accountId = accountId;
        this.ownerName = ownerName;
        this.balance = balance;
        this.version = version;
        this.lastUpdatedAt = lastUpdatedAt;
    }

    public String getAccountId() {
        return accountId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public Instant getLastUpdatedAt() {
        return lastUpdatedAt;
    }

    public void setLastUpdatedAt(Instant lastUpdatedAt) {
        this.lastUpdatedAt = lastUpdatedAt;
    }
}
