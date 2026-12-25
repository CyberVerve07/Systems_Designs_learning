package com.systemdesign.cqrs.query;

import com.systemdesign.cqrs.command.OrderCommandService.OrderCreatedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class OrderProjectionListener {

    private final OrderReadViewRepository readRepository;

    public OrderProjectionListener(OrderReadViewRepository readRepository) {
        this.readRepository = readRepository;
    }

    @EventListener
    public void onOrderCreated(OrderCreatedEvent event) {
        String summary = event.quantity() + "x " + event.productName();
        readRepository.save(new OrderReadViewEntity(
                event.orderId(), event.customerId(), summary, event.totalAmount(), event.status()));
    }
}
