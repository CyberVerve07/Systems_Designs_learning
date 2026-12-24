package com.systemdesign.eventsourcing.store;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EventStoreRepository extends JpaRepository<EventEntity, String> {
    List<EventEntity> findByAggregateIdAndVersionGreaterThanOrderByVersionAsc(String aggregateId, long version);
    List<EventEntity> findByAggregateIdAndVersionLessThanEqualOrderByVersionAsc(String aggregateId, long maxVersion);
    List<EventEntity> findByAggregateIdOrderByVersionAsc(String aggregateId);
}
