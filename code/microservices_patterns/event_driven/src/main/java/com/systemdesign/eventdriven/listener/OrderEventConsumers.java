package com.systemdesign.eventdriven.listener;

import com.systemdesign.eventdriven.event.OrderPlacedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/** Independent consumers reacting asynchronously to OrderPlacedEvent (Fan-Out). */
@Component
public class OrderEventConsumers {

    private static final Logger log = LoggerFactory.getLogger(OrderEventConsumers.class);

    @Async
    @EventListener
    public void onOrderPlacedUpdateInventory(OrderPlacedEvent event) {
        log.info("[Inventory Consumer] Reserving stock for orderId={}", event.orderId());
    }

    @Async
    @EventListener
    public void onOrderPlacedSendEmail(OrderPlacedEvent event) {
        log.info("[Notification Consumer] Sending confirmation email to userId={} for orderId={}",
                event.userId(), event.orderId());
    }

    @Async
    @EventListener
    public void onOrderPlacedTrackAnalytics(OrderPlacedEvent event) {
        log.info("[Analytics Consumer] Recording revenue={} for orderId={}", event.amount(), event.orderId());
    }
}
