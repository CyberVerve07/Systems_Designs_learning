package com.systemdesign.booking.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "seats",
        indexes = @Index(name = "idx_show_status", columnList = "showId, status")
)
public class SeatEntity {

    @Id
    private String id; // e.g. "show-101:A1"

    @Column(nullable = false)
    private String showId;

    @Column(nullable = false)
    private String seatNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SeatStatus status;

    private String heldBy;
    private Instant heldUntil;

    @Version
    private long version;

    public SeatEntity() {
    }

    public SeatEntity(String id, String showId, String seatNumber, SeatStatus status) {
        this.id = id;
        this.showId = showId;
        this.seatNumber = seatNumber;
        this.status = status;
    }

    public String getId() { return id; }
    public String getShowId() { return showId; }
    public String getSeatNumber() { return seatNumber; }
    public SeatStatus getStatus() { return status; }
    public String getHeldBy() { return heldBy; }
    public Instant getHeldUntil() { return heldUntil; }
    public long getVersion() { return version; }
}
