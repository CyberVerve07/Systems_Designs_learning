package com.systemdesign.cqrs.command;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderCommandRepository extends JpaRepository<OrderCommandEntity, String> {
}
