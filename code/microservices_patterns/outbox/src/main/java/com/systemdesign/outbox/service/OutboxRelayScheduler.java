package com.systemdesign.outbox.service;

import com.systemdesign.outbox.model.OutboxEventEntity;
import com.systemdesign.outbox.repository.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Component
public class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);
    private final OutboxRepository outboxRepository;

    public OutboxRelayScheduler(OutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    /**
     * Polling Publisher (alternative to Debezium CDC): relays PENDING events to the broker.
     */
    @Scheduled(fixedDelay = 3000)
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEventEntity> pending = outboxRepository.findByStatusOrderByCreatedAtAsc("PENDING");
        for (OutboxEventEntity event : pending) {
            log.info("Relaying Outbox eventId={} type={} payload={}",
                    event.getEventId(), event.getEventType(), event.getPayload());
            event.setStatus("PUBLISHED");
            event.setPublishedAt(Instant.now());
            outboxRepository.save(event);
        }
    }
}
