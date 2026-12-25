package com.systemdesign.cqrs.query;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Denormalized Read-Side Projection optimized for fast UI queries without JOINs. */
@Entity
@Table(name = "orders_read_view")
public class OrderReadViewEntity {

    @Id
    private String orderId;
    private String customerId;
    private String summaryText;
    private BigDecimal totalAmount;
    private String status;

    public OrderReadViewEntity() {
    }

    public OrderReadViewEntity(String orderId, String customerId, String summaryText,
                               BigDecimal totalAmount, String status) {
        this.orderId = orderId;
        this.customerId = customerId;
        this.summaryText = summaryText;
        this.totalAmount = totalAmount;
        this.status = status;
    }

    public String getOrderId() { return orderId; }
    public String getCustomerId() { return customerId; }
    public String getSummaryText() { return summaryText; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getStatus() { return status; }
}
