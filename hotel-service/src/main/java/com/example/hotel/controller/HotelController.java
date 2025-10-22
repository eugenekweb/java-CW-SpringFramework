package com.example.hotel.controller;

import com.example.hotel.entity.Hotel;
import com.example.hotel.mapper.HotelMapper;
import com.example.hotel.service.HotelService;
import com.example.shared.dto.HotelDto;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(ApiConstants.API_PREFIX + "/hotels")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Hotel Management", description = "Hotel CRUD operations")
@SecurityRequirement(name = "Bearer Authentication")
public class HotelController {

    private final HotelService hotelService;
    private final HotelMapper hotelMapper;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create hotel (ADMIN only)")
    public ResponseEntity<HotelDto> createHotel(@Valid @RequestBody HotelDto hotelDto) {
        log.info("Request to create hotel: {}", hotelDto.getName());
        Hotel hotel = hotelMapper.toEntity(hotelDto);
        Hotel created = hotelService.createHotel(hotel);
        return ResponseEntity.status(HttpStatus.CREATED).body(hotelMapper.toDto(created));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "Get all hotels")
    public ResponseEntity<List<HotelDto>> getAllHotels(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        log.debug("Request to get all hotels, page: {}, size: {}", page, size);
        Pageable pageable = PageRequest.of(page, size);
        Page<Hotel> hotelsPage = hotelService.getAllHotels(pageable);
        return ResponseEntity.ok(hotelMapper.toDtoList(hotelsPage.getContent()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @Operation(summary = "Get hotel by ID")
    public ResponseEntity<HotelDto> getHotelById(@PathVariable Long id) {
        log.debug("Request to get hotel by id: {}", id);
        Hotel hotel = hotelService.getHotelById(id);
        return ResponseEntity.ok(hotelMapper.toDto(hotel));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update hotel (ADMIN only)")
    public ResponseEntity<HotelDto> updateHotel(@PathVariable Long id, @Valid @RequestBody HotelDto hotelDto) {
        log.info("Request to update hotel id: {}", id);
        Hotel hotelDetails = hotelMapper.toEntity(hotelDto);
        Hotel updated = hotelService.updateHotel(id, hotelDetails);
        return ResponseEntity.ok(hotelMapper.toDto(updated));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete hotel (ADMIN only)")
    public ResponseEntity<Void> deleteHotel(@PathVariable Long id) {
        log.info("Request to delete hotel id: {}", id);
        hotelService.deleteHotel(id);
        return ResponseEntity.noContent().build();
    }
}
