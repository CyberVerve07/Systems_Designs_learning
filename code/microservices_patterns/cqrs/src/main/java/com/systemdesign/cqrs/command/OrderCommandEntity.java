package com.systemdesign.cqrs.command;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Normalized Write-Side Entity optimized for transactional consistency. */
@Entity
@Table(name = "orders_write")
public class OrderCommandEntity {

    @Id
    private String orderId;
    private String customerId;
    private String productName;
    private int quantity;
    private BigDecimal totalAmount;
    private String status;
    private Instant createdAt;

    public OrderCommandEntity() {
    }

    public OrderCommandEntity(String orderId, String customerId, String productName,
                              int quantity, BigDecimal totalAmount, String status, Instant createdAt) {
        this.orderId = orderId;
        this.customerId = customerId;
        this.productName = productName;
        this.quantity = quantity;
        this.totalAmount = totalAmount;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getOrderId() { return orderId; }
    public String getCustomerId() { return customerId; }
    public String getProductName() { return productName; }
    public int getQuantity() { return quantity; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
