package com.systemdesign.eventsourcing.event;

import java.math.BigDecimal;

public class MoneyWithdrawnEvent extends DomainEvent {
    private BigDecimal amount;

    public MoneyWithdrawnEvent() {
    }

    public MoneyWithdrawnEvent(String aggregateId, long version, BigDecimal amount) {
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
