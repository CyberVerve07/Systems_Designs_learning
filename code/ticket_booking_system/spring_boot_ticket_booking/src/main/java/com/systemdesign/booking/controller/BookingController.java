package com.systemdesign.booking.controller;

import com.systemdesign.booking.exception.SeatConflictException;
import com.systemdesign.booking.model.SeatEntity;
import com.systemdesign.booking.service.TicketBookingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    public record BookingRequest(List<String> seatIds, String userId) {}

    private final TicketBookingService bookingService;

    public BookingController(TicketBookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping("/shows/{showId}/seats")
    public ResponseEntity<List<SeatEntity>> getSeats(@PathVariable String showId) {
        return ResponseEntity.ok(bookingService.getSeatsForShow(showId));
    }

    @PostMapping("/hold")
    public ResponseEntity<TicketBookingService.HoldResponse> holdSeats(@RequestBody BookingRequest request) {
        return ResponseEntity.ok(bookingService.holdSeats(request.seatIds(), request.userId()));
    }

    @PostMapping("/confirm")
    public ResponseEntity<TicketBookingService.ConfirmResponse> confirmBooking(@RequestBody BookingRequest request) {
        return ResponseEntity.ok(bookingService.confirmBooking(request.seatIds(), request.userId()));
    }

    @DeleteMapping("/hold")
    public ResponseEntity<Map<String, String>> cancelHold(@RequestBody BookingRequest request) {
        bookingService.cancelHold(request.seatIds(), request.userId());
        return ResponseEntity.ok(Map.of("status", "RELEASED"));
    }

    @ExceptionHandler(SeatConflictException.class)
    public ResponseEntity<Map<String, String>> handleConflict(SeatConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "SEAT_CONFLICT", "message", ex.getMessage()));
    }
}
