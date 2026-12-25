package com.systemdesign.cqrs.command;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class OrderCommandService {

    public record OrderCreatedEvent(String orderId, String customerId, String productName,
                                    int quantity, BigDecimal totalAmount, String status) {}

    private final OrderCommandRepository commandRepository;
    private final ApplicationEventPublisher eventPublisher;

    public OrderCommandService(OrderCommandRepository commandRepository,
                               ApplicationEventPublisher eventPublisher) {
        this.commandRepository = commandRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public OrderCommandEntity createOrder(String customerId, String productName, int quantity, BigDecimal unitPrice) {
        String orderId = "ord-" + UUID.randomUUID().toString().substring(0, 8);
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(quantity));

        OrderCommandEntity entity = new OrderCommandEntity(
                orderId, customerId, productName, quantity, total, "CONFIRMED", Instant.now());
        commandRepository.save(entity);

        // Emit domain event so the Read Model updates independently
        eventPublisher.publishEvent(new OrderCreatedEvent(
                orderId, customerId, productName, quantity, total, "CONFIRMED"));
        return entity;
    }
}
