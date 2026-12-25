package com.systemdesign.cqrs.query;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OrderReadViewRepository extends JpaRepository<OrderReadViewEntity, String> {
    List<OrderReadViewEntity> findByCustomerId(String customerId);
}
