package com.systemdesign.cqrs.controller;

import com.systemdesign.cqrs.command.OrderCommandEntity;
import com.systemdesign.cqrs.command.OrderCommandService;
import com.systemdesign.cqrs.query.OrderReadViewEntity;
import com.systemdesign.cqrs.query.OrderReadViewRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/cqrs/orders")
public class OrderCqrsController {

    private final OrderCommandService commandService;
    private final OrderReadViewRepository readRepository;

    public OrderCqrsController(OrderCommandService commandService, OrderReadViewRepository readRepository) {
        this.commandService = commandService;
        this.readRepository = readRepository;
    }

    @PostMapping
    public ResponseEntity<OrderCommandEntity> createOrder(@RequestBody Map<String, Object> req) {
        String customerId = (String) req.getOrDefault("customerId", "cust-1");
        String productName = (String) req.getOrDefault("productName", "Laptop");
        int quantity = Integer.parseInt(req.getOrDefault("quantity", "1").toString());
        BigDecimal unitPrice = new BigDecimal(req.getOrDefault("unitPrice", "999.00").toString());
        return ResponseEntity.ok(commandService.createOrder(customerId, productName, quantity, unitPrice));
    }

    @GetMapping
    public ResponseEntity<List<OrderReadViewEntity>> listOrders(@RequestParam(required = false) String customerId) {
        List<OrderReadViewEntity> results = (customerId != null)
                ? readRepository.findByCustomerId(customerId)
                : readRepository.findAll();
        return ResponseEntity.ok(results);
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderReadViewEntity> getOrder(@PathVariable String id) {
        return readRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
