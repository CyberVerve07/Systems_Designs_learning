package com.systemdesign.eventsourcing.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.systemdesign.eventsourcing.domain.BankAccountAggregate;
import com.systemdesign.eventsourcing.event.AccountCreatedEvent;
import com.systemdesign.eventsourcing.event.DomainEvent;
import com.systemdesign.eventsourcing.event.MoneyDepositedEvent;
import com.systemdesign.eventsourcing.event.MoneyWithdrawnEvent;
import com.systemdesign.eventsourcing.projection.AccountSummaryEntity;
import com.systemdesign.eventsourcing.projection.AccountSummaryRepository;
import com.systemdesign.eventsourcing.store.EventEntity;
import com.systemdesign.eventsourcing.store.EventStoreRepository;
import com.systemdesign.eventsourcing.store.SnapshotEntity;
import com.systemdesign.eventsourcing.store.SnapshotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class BankAccountEventService {

    private static final String AGGREGATE_TYPE = "BankAccount";
    private static final long SNAPSHOT_INTERVAL = 5L; // Save snapshot every 5 events

    private final EventStoreRepository eventStore;
    private final SnapshotRepository snapshotRepository;
    private final AccountSummaryRepository summaryRepository;
    private final ObjectMapper objectMapper;

    public BankAccountEventService(EventStoreRepository eventStore,
                                   SnapshotRepository snapshotRepository,
                                   AccountSummaryRepository summaryRepository,
                                   ObjectMapper objectMapper) {
        this.eventStore = eventStore;
        this.snapshotRepository = snapshotRepository;
        this.summaryRepository = summaryRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public BankAccountAggregate createAccount(String ownerName, BigDecimal initialBalance) {
        String accountId = "acc-" + UUID.randomUUID().toString().substring(0, 8);
        AccountCreatedEvent event = new AccountCreatedEvent(accountId, 1L, ownerName, initialBalance);

        BankAccountAggregate aggregate = new BankAccountAggregate();
        aggregate.apply(event);

        appendAndProject(aggregate, event);
        return aggregate;
    }

    @Transactional
    public BankAccountAggregate deposit(String accountId, BigDecimal amount) {
        BankAccountAggregate aggregate = rehydrate(accountId);
        aggregate.validateDeposit(amount);

        long nextVersion = aggregate.getVersion() + 1;
        MoneyDepositedEvent event = new MoneyDepositedEvent(accountId, nextVersion, amount);
        aggregate.apply(event);

        appendAndProject(aggregate, event);
        return aggregate;
    }

    @Transactional
    public BankAccountAggregate withdraw(String accountId, BigDecimal amount) {
        BankAccountAggregate aggregate = rehydrate(accountId);
        aggregate.validateWithdraw(amount);

        long nextVersion = aggregate.getVersion() + 1;
        MoneyWithdrawnEvent event = new MoneyWithdrawnEvent(accountId, nextVersion, amount);
        aggregate.apply(event);

        appendAndProject(aggregate, event);
        return aggregate;
    }

    /**
     * Rehydrates Aggregate from latest Snapshot + subsequent Events.
     */
    public BankAccountAggregate rehydrate(String accountId) {
        BankAccountAggregate aggregate = snapshotRepository.findById(accountId)
                .map(s -> new BankAccountAggregate(s.getAggregateId(), s.getOwnerName(), s.getBalance(), s.getVersion()))
                .orElseGet(BankAccountAggregate::new);

        List<EventEntity> deltaEvents = eventStore
                .findByAggregateIdAndVersionGreaterThanOrderByVersionAsc(accountId, aggregate.getVersion());

        if (aggregate.getVersion() == 0 && deltaEvents.isEmpty()) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }

        for (EventEntity entity : deltaEvents) {
            aggregate.apply(deserialize(entity));
        }
        return aggregate;
    }

    /**
     * Time-Travel Query: Reconstruct exact account state at any historical version.
     */
    public BankAccountAggregate getAccountStateAtVersion(String accountId, long targetVersion) {
        List<EventEntity> events = eventStore
                .findByAggregateIdAndVersionLessThanEqualOrderByVersionAsc(accountId, targetVersion);
        if (events.isEmpty()) {
            throw new IllegalArgumentException("No events found for account " + accountId + " up to version " + targetVersion);
        }
        BankAccountAggregate aggregate = new BankAccountAggregate();
        for (EventEntity entity : events) {
            aggregate.apply(deserialize(entity));
        }
        return aggregate;
    }

    public List<EventEntity> getAuditHistory(String accountId) {
        return eventStore.findByAggregateIdOrderByVersionAsc(accountId);
    }

    public AccountSummaryEntity getReadSummary(String accountId) {
        return summaryRepository.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Summary not found for: " + accountId));
    }

    private void appendAndProject(BankAccountAggregate aggregate, DomainEvent event) {
        // 1. Append to Event Store (UNIQUE(aggregate_id, version) enforces Optimistic Concurrency)
        EventEntity entity = new EventEntity(
                event.getEventId(),
                event.getAggregateId(),
                AGGREGATE_TYPE,
                event.getVersion(),
                event.getClass().getSimpleName(),
                serialize(event),
                event.getOccurredAt()
        );
        eventStore.save(entity);

        // 2. Update CQRS Read Projection
        summaryRepository.save(new AccountSummaryEntity(
                aggregate.getAccountId(),
                aggregate.getOwnerName(),
                aggregate.getBalance(),
                aggregate.getVersion(),
                Instant.now()
        ));

        // 3. Save Snapshot every N events
        if (aggregate.getVersion() % SNAPSHOT_INTERVAL == 0) {
            snapshotRepository.save(new SnapshotEntity(
                    aggregate.getAccountId(),
                    aggregate.getOwnerName(),
                    aggregate.getBalance(),
                    aggregate.getVersion(),
                    Instant.now()
            ));
        }
    }

    private String serialize(DomainEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize event", e);
        }
    }

    private DomainEvent deserialize(EventEntity entity) {
        try {
            return objectMapper.readValue(entity.getPayload(), DomainEvent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize event " + entity.getEventId(), e);
        }
    }
}
