package com.systemdesign.saga.orchestrator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class OrderSagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaOrchestrator.class);

    public record SagaResult(String sagaId, String orderId, String status, List<String> executionLog) {}

    public SagaResult executeOrderSaga(String sku, int qty, BigDecimal amount, boolean simulatePaymentFailure) {
        String sagaId = "saga-" + UUID.randomUUID().toString().substring(0, 8);
        String orderId = "ord-" + UUID.randomUUID().toString().substring(0, 8);
        List<String> steps = new ArrayList<>();

        boolean inventoryReserved = false;
        boolean paymentCharged = false;

        try {
            // Step 1: Reserve Inventory
            steps.add("1. InventoryService.reserve(sku=" + sku + ", qty=" + qty + ") -> OK");
            inventoryReserved = true;

            // Step 2: Charge Payment
            if (simulatePaymentFailure) {
                throw new IllegalStateException("Payment gateway declined card for amount=" + amount);
            }
            steps.add("2. PaymentService.charge(orderId=" + orderId + ", amount=" + amount + ") -> OK");
            paymentCharged = true;

            // Step 3: Confirm Shipment
            steps.add("3. ShippingService.schedule(orderId=" + orderId + ") -> OK");
            return new SagaResult(sagaId, orderId, "COMPLETED", steps);

        } catch (Exception ex) {
            log.warn("Saga {} failed: {}. Executing compensations...", sagaId, ex.getMessage());
            steps.add("ERROR: " + ex.getMessage());

            // Reverse-order Compensating Transactions
            if (paymentCharged) {
                steps.add("COMPENSATE: PaymentService.refund(orderId=" + orderId + ")");
            }
            if (inventoryReserved) {
                steps.add("COMPENSATE: InventoryService.release(sku=" + sku + ", qty=" + qty + ")");
            }
            return new SagaResult(sagaId, orderId, "ROLLED_BACK", steps);
        }
    }
}
