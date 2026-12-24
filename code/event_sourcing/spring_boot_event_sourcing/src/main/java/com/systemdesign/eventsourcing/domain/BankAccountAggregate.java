package com.systemdesign.eventsourcing.domain;

import com.systemdesign.eventsourcing.event.AccountCreatedEvent;
import com.systemdesign.eventsourcing.event.DomainEvent;
import com.systemdesign.eventsourcing.event.MoneyDepositedEvent;
import com.systemdesign.eventsourcing.event.MoneyWithdrawnEvent;

import java.math.BigDecimal;

/**
 * Pure Domain Aggregate reconstructed (rehydrated) from Snapshot + DomainEvents.
 */
public class BankAccountAggregate {

    private String accountId;
    private String ownerName;
    private BigDecimal balance = BigDecimal.ZERO;
    private long version = 0;

    public BankAccountAggregate() {
    }

    public BankAccountAggregate(String accountId, String ownerName, BigDecimal balance, long version) {
        this.accountId = accountId;
        this.ownerName = ownerName;
        this.balance = balance;
        this.version = version;
    }

    public void apply(DomainEvent event) {
        if (event instanceof AccountCreatedEvent created) {
            this.accountId = created.getAggregateId();
            this.ownerName = created.getOwnerName();
            this.balance = created.getInitialBalance();
        } else if (event instanceof MoneyDepositedEvent deposited) {
            this.balance = this.balance.add(deposited.getAmount());
        } else if (event instanceof MoneyWithdrawnEvent withdrawn) {
            this.balance = this.balance.subtract(withdrawn.getAmount());
        }
        this.version = event.getVersion();
    }

    public void validateDeposit(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Deposit amount must be positive");
        }
    }

    public void validateWithdraw(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Withdrawal amount must be positive");
        }
        if (this.balance.compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient funds: balance=" + balance + ", requested=" + amount);
        }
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

    public long getVersion() {
        return version;
    }
}
