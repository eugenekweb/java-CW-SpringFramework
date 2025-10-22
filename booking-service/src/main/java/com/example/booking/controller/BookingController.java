package com.example.booking.controller;

import com.example.booking.entity.Booking;
import com.example.booking.mapper.BookingMapper;
import com.example.booking.service.BookingSagaService;
import com.example.booking.service.UserService;
import com.example.shared.dto.BookingDto;
import com.example.shared.dto.CreateBookingRequest;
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
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping(ApiConstants.API_PREFIX)
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Booking Management")
@SecurityRequirement(name = "Bearer Authentication")
public class BookingController {

    private final BookingSagaService sagaService;
    private final UserService userService;
    private final BookingMapper bookingMapper;

    @PostMapping("/booking")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Create booking")
    public ResponseEntity<BookingDto> createBooking(
            @Valid @RequestBody CreateBookingRequest request,
            Authentication auth) {

        String username = auth.getName();
        Long userId = userService.findByUsername(username).getId();

        log.info("Creating booking for user: {} ({})", username, userId);

        Booking booking = sagaService.createBooking(userId, request);
        BookingDto dto = bookingMapper.toDto(booking);

        return ResponseEntity.ok(dto);
    }

    @GetMapping("/bookings")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Get user booking history")
    public ResponseEntity<List<BookingDto>> getHistory(
            Authentication auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String username = auth.getName();
        Long userId = userService.findByUsername(username).getId();

        log.debug("Fetching booking history for user: {} ({}), page: {}, size: {}", username, userId, page, size);

        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<Booking> bookingsPage = sagaService.getUserBookings(userId, pageable);
        List<BookingDto> dtos = bookingsPage.getContent().stream()
                .map(bookingMapper::toDto)
                .collect(Collectors.toList());

        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/booking/{id}")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Get booking by ID")
    public ResponseEntity<BookingDto> getById(@PathVariable Long id, Authentication auth) {
        String username = auth.getName();
        Long userId = userService.findByUsername(username).getId();

        log.debug("Fetching booking {} for user: {} ({})", id, username, userId);

        Booking booking = sagaService.getUserBookingById(userId, id);
        BookingDto dto = bookingMapper.toDto(booking);

        return ResponseEntity.ok(dto);
    }

    @DeleteMapping("/booking/{id}")
    @PreAuthorize("hasRole('USER')")
    @Operation(summary = "Cancel booking")
    public ResponseEntity<Void> cancelBooking(@PathVariable Long id, Authentication auth) {
        String username = auth.getName();
        Long userId = userService.findByUsername(username).getId();

        log.info("Cancelling booking {} for user: {} ({})", id, username, userId);

        sagaService.cancelBooking(userId, id);

        return ResponseEntity.noContent().build();
    }

}
