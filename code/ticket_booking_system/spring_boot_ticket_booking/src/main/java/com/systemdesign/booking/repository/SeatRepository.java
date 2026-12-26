package com.systemdesign.booking.repository;

import com.systemdesign.booking.model.SeatEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface SeatRepository extends JpaRepository<SeatEntity, String> {

    List<SeatEntity> findByShowIdOrderBySeatNumberAsc(String showId);

    /**
     * Phase 1 (Atomic Conditional Hold):
     * Claims a seat only if AVAILABLE or its previous 7-minute hold has expired (lazy expiry).
     * Returns 1 if acquired, 0 if another user already holds or booked it.
     */
    @Modifying
    @Query("""
            UPDATE SeatEntity s
            SET s.status = com.systemdesign.booking.model.SeatStatus.HELD,
                s.heldBy = :userId,
                s.heldUntil = :heldUntil,
                s.version = s.version + 1
            WHERE s.id = :seatId
              AND (s.status = com.systemdesign.booking.model.SeatStatus.AVAILABLE
                   OR (s.status = com.systemdesign.booking.model.SeatStatus.HELD AND s.heldUntil < :now))
            """)
    int holdSeatAtomically(@Param("seatId") String seatId,
                           @Param("userId") String userId,
                           @Param("heldUntil") Instant heldUntil,
                           @Param("now") Instant now);

    /**
     * Phase 2 (Atomic Payment Confirmation):
     * Converts HELD -> BOOKED only if still held by the same user within the 7-minute window.
     * Returns 0 if hold expired and another user claimed it (caller must trigger refund!).
     */
    @Modifying
    @Query("""
            UPDATE SeatEntity s
            SET s.status = com.systemdesign.booking.model.SeatStatus.BOOKED,
                s.heldUntil = NULL,
                s.version = s.version + 1
            WHERE s.id = :seatId
              AND s.status = com.systemdesign.booking.model.SeatStatus.HELD
              AND s.heldBy = :userId
              AND s.heldUntil >= :now
            """)
    int confirmSeatAtomically(@Param("seatId") String seatId,
                              @Param("userId") String userId,
                              @Param("now") Instant now);

    /**
     * Releases a user's hold explicitly (e.g. user cancelled payment).
     */
    @Modifying
    @Query("""
            UPDATE SeatEntity s
            SET s.status = com.systemdesign.booking.model.SeatStatus.AVAILABLE,
                s.heldBy = NULL,
                s.heldUntil = NULL,
                s.version = s.version + 1
            WHERE s.id = :seatId
              AND s.status = com.systemdesign.booking.model.SeatStatus.HELD
              AND s.heldBy = :userId
            """)
    int releaseHoldAtomically(@Param("seatId") String seatId, @Param("userId") String userId);

    /**
     * Background Sweeper: resets expired HELD seats back to AVAILABLE.
     */
    @Modifying
    @Query("""
            UPDATE SeatEntity s
            SET s.status = com.systemdesign.booking.model.SeatStatus.AVAILABLE,
                s.heldBy = NULL,
                s.heldUntil = NULL,
                s.version = s.version + 1
            WHERE s.status = com.systemdesign.booking.model.SeatStatus.HELD
              AND s.heldUntil < :now
            """)
    int releaseExpiredHolds(@Param("now") Instant now);
}
