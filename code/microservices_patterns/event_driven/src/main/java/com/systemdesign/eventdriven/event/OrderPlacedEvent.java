package com.systemdesign.eventdriven.event;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderPlacedEvent(String orderId, String userId, BigDecimal amount, Instant occurredAt) {
}
