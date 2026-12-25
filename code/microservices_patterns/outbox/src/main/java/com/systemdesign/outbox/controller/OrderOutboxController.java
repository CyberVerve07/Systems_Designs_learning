package com.systemdesign.outbox.controller;

import com.systemdesign.outbox.model.OrderEntity;
import com.systemdesign.outbox.model.OutboxEventEntity;
import com.systemdesign.outbox.repository.OutboxRepository;
import com.systemdesign.outbox.service.OrderOutboxService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/outbox")
public class OrderOutboxController {

    private final OrderOutboxService outboxService;
    private final OutboxRepository outboxRepository;

    public OrderOutboxController(OrderOutboxService outboxService, OutboxRepository outboxRepository) {
        this.outboxService = outboxService;
        this.outboxRepository = outboxRepository;
    }

    @PostMapping("/orders")
    public ResponseEntity<OrderEntity> createOrder(@RequestBody Map<String, Object> req) {
        String userId = (String) req.getOrDefault("userId", "user-1");
        BigDecimal amount = new BigDecimal(req.getOrDefault("amount", "199.00").toString());
        return ResponseEntity.ok(outboxService.createOrderWithOutbox(userId, amount));
    }

    @GetMapping("/events")
    public ResponseEntity<List<OutboxEventEntity>> listOutboxEvents() {
        return ResponseEntity.ok(outboxRepository.findAll());
    }
}
