package com.systemdesign.outbox.repository;

import com.systemdesign.outbox.model.OrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
}
