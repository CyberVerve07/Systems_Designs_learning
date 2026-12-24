package com.systemdesign.eventsourcing.event;

import java.math.BigDecimal;

public class AccountCreatedEvent extends DomainEvent {
    private String ownerName;
    private BigDecimal initialBalance;

    public AccountCreatedEvent() {
    }

    public AccountCreatedEvent(String aggregateId, long version, String ownerName, BigDecimal initialBalance) {
        super(aggregateId, version);
        this.ownerName = ownerName;
        this.initialBalance = initialBalance;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public BigDecimal getInitialBalance() {
        return initialBalance;
    }

    public void setInitialBalance(BigDecimal initialBalance) {
        this.initialBalance = initialBalance;
    }
}
