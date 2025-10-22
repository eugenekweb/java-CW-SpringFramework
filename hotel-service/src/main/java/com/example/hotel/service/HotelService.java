package com.example.hotel.service;

import com.example.hotel.entity.Hotel;
import com.example.hotel.repository.HotelRepository;
import com.example.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class HotelService {

    private final HotelRepository hotelRepository;

    @Transactional
    public Hotel createHotel(Hotel hotel) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Creating hotel: {}", correlationId, hotel.getName());
        return hotelRepository.save(hotel);
    }

    @Transactional(readOnly = true)
    public Page<Hotel> getAllHotels(Pageable pageable) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching all hotels with pagination", correlationId);
        return hotelRepository.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public Hotel getHotelById(Long id) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching hotel by id: {}", correlationId, id);
        return hotelRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Hotel not found with id: " + id));
    }

    @Transactional
    public Hotel updateHotel(Long id, Hotel hotelDetails) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Updating hotel id: {}", correlationId, id);
        Hotel hotel = getHotelById(id);
        hotel.setName(hotelDetails.getName());
        hotel.setAddress(hotelDetails.getAddress());
        return hotelRepository.save(hotel);
    }

    @Transactional
    public void deleteHotel(Long id) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Deleting hotel id: {}", correlationId, id);
        Hotel hotel = getHotelById(id);
        hotelRepository.delete(hotel);
    }
}

