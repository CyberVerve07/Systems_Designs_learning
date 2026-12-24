package com.systemdesign.kafka.controller;

import com.systemdesign.kafka.model.OrderEvent;
import com.systemdesign.kafka.producer.OrderEventProducer;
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
@RequestMapping("/api/kafka/orders")
public class OrderKafkaController {

    private final OrderEventProducer producer;

    public OrderKafkaController(OrderEventProducer producer) {
        this.producer = producer;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> publishOrder(@RequestBody Map<String, Object> req) {
        String orderId = (String) req.getOrDefault("orderId", "ord-" + UUID.randomUUID().toString().substring(0, 8));
        String userId = (String) req.getOrDefault("userId", "user-1");
        BigDecimal amount = new BigDecimal(req.getOrDefault("amount", "99.99").toString());
        boolean poisonPill = Boolean.parseBoolean(req.getOrDefault("simulatePoisonPill", "false").toString());

        producer.publish(new OrderEvent(orderId, userId, amount, poisonPill, Instant.now()));
        return ResponseEntity.accepted().body(Map.of("status", "QUEUED", "orderId", orderId));
    }
}
