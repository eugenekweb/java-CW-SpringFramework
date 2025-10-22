package com.example.hotel.controller;

import com.example.hotel.entity.Room;
import com.example.hotel.mapper.RoomMapper;
import com.example.hotel.service.RoomService;
import com.example.shared.dto.RoomDto;
import com.example.shared.constants.ApiConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping(ApiConstants.API_PREFIX + "/rooms")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Room Management", description = "Room operations and availability")
@SecurityRequirement(name = "Bearer Authentication")
public class RoomController {

    private final RoomService roomService;
    private final RoomMapper roomMapper;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create room (ADMIN only)")
    public ResponseEntity<RoomDto> createRoom(@Valid @RequestBody RoomDto roomDto) {
        log.info("Request to create room: {} for hotel: {}", roomDto.getNumber(), roomDto.getHotelId());
        Room room = roomMapper.toEntity(roomDto);
        Room created = roomService.createRoom(room);
        return ResponseEntity.status(HttpStatus.CREATED).body(roomMapper.toDto(created));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "Get available rooms for date range")
    public ResponseEntity<List<RoomDto>> getAvailableRooms(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        log.debug("Request to get available rooms for {} to {}, page: {}, size: {}",
                startDate, endDate, page, size);
        Pageable pageable = PageRequest.of(page, size);
        Page<Room> roomsPage = roomService.getAvailableRooms(startDate, endDate, pageable);
        return ResponseEntity.ok(roomMapper.toDtoList(roomsPage.getContent()));
    }

    // INTERNAL endpoint - protected by X-Internal-Token header (see
    // InternalServiceFilter)
    @GetMapping("/recommend")
    @Operation(summary = "Get recommended rooms sorted by timesBooked", description = "**INTERNAL ENDPOINT** - Protected by X-Internal-Token. "
            +
            "Used by Booking Service for auto-select feature. " +
            "Should NOT be called directly from external clients. " +
            "Returns available rooms sorted by timesBooked (ascending) for load balancing.")
    public ResponseEntity<List<RoomDto>> getRecommendedRooms(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        log.debug("Request to get recommended rooms for {} to {}, page: {}, size: {}",
                startDate, endDate, page, size);
        Pageable pageable = PageRequest.of(page, size);
        Page<Room> roomsPage = roomService.getRecommendedRooms(startDate, endDate, pageable);
        return ResponseEntity.ok(roomMapper.toDtoList(roomsPage.getContent()));
    }

    // INTERNAL endpoint - protected by X-Internal-Token header (see
    // InternalServiceFilter)
    @PostMapping("/{id}/confirm-availability")
    @Operation(summary = "Confirm room availability", description = "**INTERNAL ENDPOINT** - Protected by X-Internal-Token. "
            +
            "First step of Saga: creates PENDING slot to reserve the room. " +
            "Idempotent - repeated calls with same requestId are safe. " +
            "Returns 409 if room is already booked for the dates.")
    public ResponseEntity<Map<String, String>> confirmAvailability(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam String requestId) {
        log.info("Request to confirm availability for room: {}, requestId: {}", id, requestId);
        roomService.confirmAvailability(id, startDate, endDate, requestId);
        return ResponseEntity.ok(Map.of("status", "confirmed", "requestId", requestId));
    }

    // INTERNAL endpoint - protected by X-Internal-Token header (see
    // InternalServiceFilter)
    @PostMapping("/confirm-booking")
    @Operation(summary = "Confirm booking and increment timesBooked", description = "**INTERNAL ENDPOINT** - Protected by X-Internal-Token. "
            +
            "Second step of Saga: changes slot status to CONFIRMED and increments room.timesBooked. " +
            "Must be called after confirm-availability with the same requestId.")
    public ResponseEntity<Map<String, String>> confirmBooking(@RequestParam String requestId) {
        log.info("Request to confirm booking for requestId: {}", requestId);
        roomService.confirmBooking(requestId);
        return ResponseEntity.ok(Map.of("status", "booking_confirmed", "requestId", requestId));
    }

    // INTERNAL endpoint - protected by X-Internal-Token header (see
    // InternalServiceFilter)
    @PostMapping("/release")
    @Operation(summary = "Release room slot (compensation)", description = "**INTERNAL ENDPOINT** - Protected by X-Internal-Token. "
            +
            "Compensation action: marks slot as CANCELLED and decrements timesBooked if it was CONFIRMED. " +
            "Idempotent - safe to call multiple times.")
    public ResponseEntity<Map<String, String>> releaseSlot(@RequestParam String requestId) {
        log.info("Request to release slot for requestId: {}", requestId);
        roomService.releaseSlot(requestId);
        return ResponseEntity.ok(Map.of("status", "released", "requestId", requestId));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update room (ADMIN only)")
    public ResponseEntity<RoomDto> updateRoom(@PathVariable Long id, @Valid @RequestBody RoomDto roomDto) {
        log.info("Request to update room id: {}", id);
        Room roomDetails = roomMapper.toEntity(roomDto);
        Room updated = roomService.updateRoom(id, roomDetails);
        return ResponseEntity.ok(roomMapper.toDto(updated));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete room (ADMIN only)")
    public ResponseEntity<Void> deleteRoom(@PathVariable Long id) {
        log.info("Request to delete room id: {}", id);
        roomService.deleteRoom(id);
        return ResponseEntity.noContent().build();
    }
}
