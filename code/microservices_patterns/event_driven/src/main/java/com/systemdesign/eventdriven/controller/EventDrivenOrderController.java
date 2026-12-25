package com.systemdesign.eventdriven.controller;

import com.systemdesign.eventdriven.event.OrderPlacedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/eda/orders")
public class EventDrivenOrderController {

    private final ApplicationEventPublisher publisher;

    public EventDrivenOrderController(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> placeOrder(@RequestBody Map<String, Object> req) {
        String orderId = "ord-" + UUID.randomUUID().toString().substring(0, 8);
        String userId = (String) req.getOrDefault("userId", "user-1");
        BigDecimal amount = new BigDecimal(req.getOrDefault("amount", "149.00").toString());

        publisher.publishEvent(new OrderPlacedEvent(orderId, userId, amount, Instant.now()));
        return ResponseEntity.accepted().body(Map.of("status", "EVENT_PUBLISHED", "orderId", orderId));
    }
}
