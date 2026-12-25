package com.systemdesign.outbox.service;

import com.systemdesign.outbox.model.OrderEntity;
import com.systemdesign.outbox.model.OutboxEventEntity;
import com.systemdesign.outbox.repository.OrderRepository;
import com.systemdesign.outbox.repository.OutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class OrderOutboxService {

    private final OrderRepository orderRepository;
    private final OutboxRepository outboxRepository;

    public OrderOutboxService(OrderRepository orderRepository, OutboxRepository outboxRepository) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
    }

    /**
     * Atomically persists both the Order and the Outbox Event in a single local ACID transaction,
     * eliminating the Dual-Write problem between DB and Kafka.
     */
    @Transactional
    public OrderEntity createOrderWithOutbox(String userId, BigDecimal amount) {
        String orderId = "ord-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        OrderEntity order = orderRepository.save(new OrderEntity(orderId, userId, amount, now));

        String payload = String.format("{\"orderId\":\"%s\",\"userId\":\"%s\",\"amount\":%s}",
                orderId, userId, amount);
        outboxRepository.save(new OutboxEventEntity(
                UUID.randomUUID().toString(), orderId, "OrderCreated", payload, "PENDING", now));

        return order;
    }
}
