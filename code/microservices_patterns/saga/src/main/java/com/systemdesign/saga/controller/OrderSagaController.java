package com.systemdesign.saga.controller;

import com.systemdesign.saga.orchestrator.OrderSagaOrchestrator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/saga/orders")
public class OrderSagaController {

    private final OrderSagaOrchestrator orchestrator;

    public OrderSagaController(OrderSagaOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping
    public ResponseEntity<OrderSagaOrchestrator.SagaResult> startSaga(@RequestBody Map<String, Object> req) {
        String sku = (String) req.getOrDefault("sku", "SKU-101");
        int qty = Integer.parseInt(req.getOrDefault("qty", "1").toString());
        BigDecimal amount = new BigDecimal(req.getOrDefault("amount", "299.00").toString());
        boolean failPayment = Boolean.parseBoolean(req.getOrDefault("simulatePaymentFailure", "false").toString());
        return ResponseEntity.ok(orchestrator.executeOrderSaga(sku, qty, amount, failPayment));
    }
}
