package com.systemdesign.booking.service;

import com.systemdesign.booking.exception.SeatConflictException;
import com.systemdesign.booking.model.SeatEntity;
import com.systemdesign.booking.model.SeatStatus;
import com.systemdesign.booking.repository.SeatRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class TicketBookingService {

    private static final Logger log = LoggerFactory.getLogger(TicketBookingService.class);

    public record HoldResponse(List<String> seatIds, String heldBy, Instant heldUntil, String message) {}
    public record ConfirmResponse(List<String> seatIds, String bookedBy, String status) {}

    private final SeatRepository seatRepository;
    private final SeatLockService seatLockService;
    private final Duration holdDuration;

    public TicketBookingService(SeatRepository seatRepository,
                                SeatLockService seatLockService,
                                @Value("${booking.hold-duration-seconds:420}") long holdDurationSeconds) {
        this.seatRepository = seatRepository;
        this.seatLockService = seatLockService;
        this.holdDuration = Duration.ofSeconds(holdDurationSeconds);
    }

    @PostConstruct
    void seedSampleSeats() {
        if (seatRepository.count() == 0) {
            for (int i = 1; i <= 5; i++) {
                seatRepository.save(new SeatEntity("show-101:A" + i, "show-101", "A" + i, SeatStatus.AVAILABLE));
            }
        }
    }

    public List<SeatEntity> getSeatsForShow(String showId) {
        return seatRepository.findByShowIdOrderBySeatNumberAsc(showId);
    }

    /**
     * Phase 1: Two-Phase Reservation (Hold).
     * 1. Sort seatIds to prevent multi-seat deadlocks.
     * 2. Acquire Redis NX EX 420 fast-path lock to absorb flash-sale spikes.
     * 3. Execute millisecond-short atomic conditional UPDATE in DB (Source of Truth).
     */
    @Transactional
    public HoldResponse holdSeats(List<String> rawSeatIds, String userId) {
        List<String> seatIds = rawSeatIds.stream().distinct().sorted().toList();
        Instant now = Instant.now();
        Instant heldUntil = now.plus(holdDuration);

        // 1. Redis fast-path guard
        for (String seatId : seatIds) {
            if (!seatLockService.tryAcquireFastLock(seatId, userId, holdDuration)) {
                releaseRedisLocks(seatIds, userId);
                throw new SeatConflictException("Seat " + seatId + " is currently held by another user");
            }
        }

        // 2. Short atomic DB conditional UPDATE (no long-lived pessimistic lock!)
        try {
            for (String seatId : seatIds) {
                int updated = seatRepository.holdSeatAtomically(seatId, userId, heldUntil, now);
                if (updated == 0) {
                    throw new SeatConflictException("Seat " + seatId + " is already held or booked");
                }
            }
            return new HoldResponse(seatIds, userId, heldUntil,
                    "Seats held for " + holdDuration.toMinutes() + " minutes. Proceed to payment.");
        } catch (RuntimeException ex) {
            releaseRedisLocks(seatIds, userId);
            throw ex;
        }
    }

    /**
     * Phase 2: Payment Webhook Confirmation.
     * Converts HELD -> BOOKED only if hold is still valid for this user.
     * If 0 rows affected, hold expired and seat was taken -> trigger automatic refund.
     */
    @Transactional
    public ConfirmResponse confirmBooking(List<String> rawSeatIds, String userId) {
        List<String> seatIds = rawSeatIds.stream().distinct().sorted().toList();
        Instant now = Instant.now();

        for (String seatId : seatIds) {
            int updated = seatRepository.confirmSeatAtomically(seatId, userId, now);
            if (updated == 0) {
                throw new SeatConflictException(
                        "Hold expired or invalid for seat " + seatId + ". Triggering automatic payment refund.");
            }
        }

        releaseRedisLocks(seatIds, userId);
        return new ConfirmResponse(seatIds, userId, "BOOKED");
    }

    @Transactional
    public void cancelHold(List<String> seatIds, String userId) {
        for (String seatId : seatIds) {
            seatRepository.releaseHoldAtomically(seatId, userId);
        }
        releaseRedisLocks(seatIds, userId);
    }

    /**
     * Background Sweeper: resets expired HELD seats every 30 seconds.
     */
    @Scheduled(fixedDelay = 30_000)
    @Transactional
    public void sweepExpiredHolds() {
        int released = seatRepository.releaseExpiredHolds(Instant.now());
        if (released > 0) {
            log.info("Sweeper released {} expired seat holds back to AVAILABLE", released);
        }
    }

    private void releaseRedisLocks(List<String> seatIds, String userId) {
        for (String seatId : seatIds) {
            seatLockService.releaseFastLock(seatId, userId);
        }
    }
}
