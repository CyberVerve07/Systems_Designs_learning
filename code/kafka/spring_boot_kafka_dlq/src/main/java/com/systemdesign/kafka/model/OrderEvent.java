package com.systemdesign.kafka.model;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderEvent(
        String orderId,
        String userId,
        BigDecimal amount,
        boolean simulatePoisonPill,
        Instant createdAt
) {
}
