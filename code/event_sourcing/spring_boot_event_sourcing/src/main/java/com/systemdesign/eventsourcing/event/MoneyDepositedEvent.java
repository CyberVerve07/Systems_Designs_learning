package com.systemdesign.eventsourcing.event;

import java.math.BigDecimal;

public class MoneyDepositedEvent extends DomainEvent {
    private BigDecimal amount;

    public MoneyDepositedEvent() {
    }

    public MoneyDepositedEvent(String aggregateId, long version, BigDecimal amount) {
        super(aggregateId, version);
        this.amount = amount;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
