package com.example.hotel.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "room_slots", uniqueConstraints = @UniqueConstraint(columnNames = { "room_id",
        "request_id" }), indexes = @Index(name = "idx_room_dates", columnList = "room_id, start_date, end_date"))
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RoomSlot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "room_id", nullable = false)
    private Long roomId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "request_id", nullable = false)
    private String requestId;

    @Column(name = "status", nullable = false)
    private String status; // PENDING, CONFIRMED, CANCELLED

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
