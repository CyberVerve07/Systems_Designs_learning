package com.systemdesign.eventsourcing.projection;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountSummaryRepository extends JpaRepository<AccountSummaryEntity, String> {
}
