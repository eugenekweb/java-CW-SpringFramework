package com.example.booking.service;

import com.example.booking.client.HotelServiceClient;
import com.example.booking.entity.Booking;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.IdempotencyRecordRepository;
import com.example.shared.dto.CreateBookingRequest;
import com.example.shared.dto.RoomDto;
import com.example.shared.entity.IdempotencyRecord;
import com.example.shared.exception.ConflictException;
import com.example.shared.exception.NotFoundException;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class BookingSagaService {

    private final BookingRepository bookingRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final HotelServiceClient hotelServiceClient;
    private final SagaCompensationService compensationService;

    @Transactional
    public Booking createBooking(Long userId, CreateBookingRequest req) {
        String mdcCorrelationId = MDC.get("X-Correlation-Id");
        String correlationId = (mdcCorrelationId != null && !mdcCorrelationId.isEmpty())
                ? mdcCorrelationId
                : UUID.randomUUID().toString();
        log.info("[{}] Starting booking saga for user: {}, correlationId: {}", mdcCorrelationId, userId, correlationId);

        // Проверка идемпотентности
        Optional<IdempotencyRecord> existingRecord = idempotencyRecordRepository.findByRequestId(correlationId);
        if (existingRecord.isPresent()) {
            log.warn("[{}] Duplicate booking request, correlationId: {}", mdcCorrelationId, correlationId);
            throw new ConflictException("Duplicate booking request");
        }

        // Создаем запись идемпотентности
        IdempotencyRecord record = new IdempotencyRecord();
        record.setRequestId(correlationId);
        record.setPayload(String.format("userId=%d, dates=%s to %s", userId, req.getStartDate(), req.getEndDate()));
        record.setStatus("PENDING");
        record.setCreatedAt(LocalDateTime.now());
        idempotencyRecordRepository.save(record);

        // 1. Если autoSelect, сначала подбираем комнату
        Long roomId;
        if (req.isAutoSelect()) {
            try {
                List<RoomDto> rooms = hotelServiceClient.getRecommendedRooms(req.getStartDate(), req.getEndDate())
                        .block();
                if (rooms == null || rooms.isEmpty()) {
                    record.setStatus("FAILED");
                    record.setErrorMessage("No rooms available for selected dates");
                    idempotencyRecordRepository.save(record);
                    throw new ConflictException("No rooms available for selected dates");
                }
                roomId = rooms.get(0).getId();
                log.info("[{}] Selected room {} for correlationId: {}", mdcCorrelationId, roomId, correlationId);
            } catch (Exception ex) {
                log.error("[{}] Failed to get recommended rooms for correlationId: {}", mdcCorrelationId, correlationId,
                        ex);
                record.setStatus("FAILED");
                record.setErrorMessage("Failed to find available rooms: " + ex.getMessage());
                idempotencyRecordRepository.save(record);
                throw new ConflictException("Failed to find available rooms: " + ex.getMessage());
            }
        } else {
            roomId = req.getRoomId();
        }

        // 2. Создаем бронь в статусе PENDING с корректным roomId
        Booking booking = new Booking();
        booking.setUserId(userId);
        booking.setRoomId(roomId);
        booking.setStartDate(req.getStartDate());
        booking.setEndDate(req.getEndDate());
        booking.setStatus("PENDING");
        booking.setCreatedAt(LocalDateTime.now());
        booking.setCorrelationId(correlationId);
        booking = bookingRepository.save(booking);

        // 3. Подтверждение доступности через Hotel Service
        try {
            hotelServiceClient.confirmAvailability(roomId, req.getStartDate(), req.getEndDate(), correlationId).block();
            log.info("[{}] Room availability confirmed for correlationId: {}", mdcCorrelationId, correlationId);

            // 4. Подтверждение бронирования (увеличение timesBooked)
            hotelServiceClient.confirmBooking(correlationId).block();
            log.info("[{}] Booking confirmed for correlationId: {}", mdcCorrelationId, correlationId);

            // 5. Обновляем статус на CONFIRMED
            booking.setStatus("CONFIRMED");
            booking = bookingRepository.save(booking);

            // Обновляем запись идемпотентности
            record.setStatus("SUCCESS");
            idempotencyRecordRepository.save(record);

            log.info("[{}] Booking saga completed successfully for correlationId: {}", mdcCorrelationId, correlationId);
            return booking;

        } catch (Exception ex) {
            log.error("[{}] Booking saga failed for correlationId: {}, performing compensation", mdcCorrelationId,
                    correlationId, ex);
            compensationService.performCompensation(booking, correlationId, record);
            throw new ConflictException("Booking failed: " + ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Page<Booking> getUserBookings(Long userId, Pageable pageable) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching bookings for user: {}", correlationId, userId);
        return bookingRepository.findByUserId(userId, pageable);
    }

    @Transactional(readOnly = true)
    public Booking getUserBookingById(Long userId, Long bookingId) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching booking {} for user: {}", correlationId, bookingId, userId);
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking not found"));

        if (!booking.getUserId().equals(userId)) {
            throw new AccessDeniedException("Access denied: booking belongs to another user");
        }

        return booking;
    }

    @Transactional
    public void cancelBooking(Long userId, Long bookingId) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Cancelling booking {} for user: {}", correlationId, bookingId, userId);

        Booking booking = getUserBookingById(userId, bookingId);

        if ("CANCELLED".equals(booking.getStatus())) {
            log.warn("[{}] Booking {} already cancelled", correlationId, bookingId);
            return; // Идемпотентность
        }

        if ("CONFIRMED".equals(booking.getStatus())) {
            // Компенсация: освобождаем слот в Hotel Service
            try {
                hotelServiceClient.releaseSlot(booking.getCorrelationId()).block();
                log.info("[{}] Released hotel slot for cancelled booking: {}", correlationId, bookingId);
            } catch (Exception ex) {
                log.error("[{}] Failed to release hotel slot for booking: {}", correlationId, bookingId, ex);
                // Продолжаем отмену локально, но логируем проблему
            }
        }

        booking.setStatus("CANCELLED");
        bookingRepository.save(booking);
        log.info("[{}] Booking {} cancelled successfully", correlationId, bookingId);
    }
}
