package com.example.hotel.service;

import com.example.hotel.entity.Room;
import com.example.hotel.entity.RoomSlot;
import com.example.hotel.repository.IdempotencyRecordRepository;
import com.example.hotel.repository.RoomRepository;
import com.example.hotel.repository.RoomSlotRepository;
import com.example.shared.entity.IdempotencyRecord;
import com.example.shared.exception.ConflictException;
import com.example.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomService {

    private final RoomRepository roomRepository;
    private final RoomSlotRepository roomSlotRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;

    @Transactional
    public Room createRoom(Room room) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Creating room: {} for hotel: {}", correlationId, room.getNumber(), room.getHotelId());

        // Инициализация timesBooked для новых комнат
        if (room.getTimesBooked() == null) {
            room.setTimesBooked(0);
        }

        return roomRepository.save(room);
    }

    @Transactional(readOnly = true)
    public Page<Room> getAvailableRooms(LocalDate startDate, LocalDate endDate, Pageable pageable) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching available rooms for period: {} to {}", correlationId, startDate, endDate);
        validateDates(startDate, endDate);
        return roomRepository.findAvailableRooms(startDate, endDate, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Room> getRecommendedRooms(LocalDate startDate, LocalDate endDate, Pageable pageable) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching recommended rooms (sorted by timesBooked) for period: {} to {}",
                correlationId, startDate, endDate);
        validateDates(startDate, endDate);
        return roomRepository.findRecommendedRooms(startDate, endDate, pageable);
    }

    @Transactional(readOnly = true)
    public Room getRoomById(Long id) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.debug("[{}] Fetching room by id: {}", correlationId, id);
        return roomRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Room not found with id: " + id));
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void confirmAvailability(Long roomId, LocalDate startDate, LocalDate endDate, String requestId) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Confirming availability for room: {}, requestId: {}", correlationId, roomId, requestId);

        validateDates(startDate, endDate);

        // Проверка идемпотентности - если запрос уже обрабатывался
        Optional<IdempotencyRecord> existingRecord = idempotencyRecordRepository.findByRequestId(requestId);
        if (existingRecord.isPresent()) {
            log.warn("[{}] Idempotent request already processed: {}, status: {}",
                    correlationId, requestId, existingRecord.get().getStatus());
            if ("SUCCESS".equals(existingRecord.get().getStatus())) {
                return; // Запрос уже успешно обработан
            }
        }

        // Создаем запись идемпотентности
        if (existingRecord.isEmpty()) {
            IdempotencyRecord record = new IdempotencyRecord();
            record.setRequestId(requestId);
            record.setPayload(String.format("roomId=%d, dates=%s to %s", roomId, startDate, endDate));
            record.setStatus("PENDING");
            record.setCreatedAt(LocalDateTime.now());
            idempotencyRecordRepository.save(record);
        }

        // Проверяем существование слота с таким requestId
        Optional<RoomSlot> existingSlot = roomSlotRepository.findByRequestId(requestId);
        if (existingSlot.isPresent()) {
            log.warn("[{}] Request already has slot: {}, status: {}",
                    correlationId, requestId, existingSlot.get().getStatus());
            if (!"PENDING".equals(existingSlot.get().getStatus())) {
                return; // Запрос уже обработан
            }
        }

        // Блокируем номер для чтения (защита от race condition)
        Room room = roomRepository.findByIdForUpdate(roomId)
                .orElseThrow(() -> new NotFoundException("Room not found with id: " + roomId));

        if (!room.getAvailable()) {
            throw new ConflictException("Room is not operationally available");
        }

        // Проверка пересечений с существующими бронированиями (под блокировкой)
        List<RoomSlot> conflicts = roomSlotRepository.findConflictingSlots(roomId, startDate, endDate);
        if (!conflicts.isEmpty()) {
            log.warn("[{}] Room {} has conflicting bookings for dates {} to {}",
                    correlationId, roomId, startDate, endDate);
            throw new ConflictException("Room is already booked for the selected dates");
        }

        // Создаем временную блокировку слота
        RoomSlot slot = new RoomSlot();
        slot.setRoomId(roomId);
        slot.setStartDate(startDate);
        slot.setEndDate(endDate);
        slot.setRequestId(requestId);
        slot.setStatus("PENDING");
        slot.setCreatedAt(LocalDateTime.now());
        roomSlotRepository.save(slot);

        // Обновляем запись идемпотентности
        existingRecord.ifPresent(record -> {
            record.setStatus("SUCCESS");
            idempotencyRecordRepository.save(record);
        });

        log.info("[{}] Availability confirmed for room: {}, requestId: {}", correlationId, roomId, requestId);
    }

    @Transactional
    public void confirmBooking(String requestId) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Confirming booking for requestId: {}", correlationId, requestId);

        RoomSlot slot = roomSlotRepository.findByRequestId(requestId)
                .orElseThrow(() -> new NotFoundException("Slot not found for requestId: " + requestId));

        if ("CONFIRMED".equals(slot.getStatus())) {
            log.warn("[{}] Booking already confirmed for requestId: {}", correlationId, requestId);
            return; // Идемпотентность
        }

        slot.setStatus("CONFIRMED");
        roomSlotRepository.save(slot);

        // Увеличиваем счетчик бронирований для алгоритма планирования
        Room room = getRoomById(slot.getRoomId());
        room.setTimesBooked(room.getTimesBooked() + 1);
        roomRepository.save(room);

        log.info("[{}] Booking confirmed, timesBooked incremented for room: {}", correlationId, room.getId());
    }

    @Transactional
    public void releaseSlot(String requestId) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Releasing slot for requestId: {}", correlationId, requestId);

        Optional<RoomSlot> slotOpt = roomSlotRepository.findByRequestId(requestId);

        if (slotOpt.isEmpty()) {
            log.warn("[{}] Slot not found for requestId: {}, nothing to release", correlationId, requestId);
            return; // Идемпотентность - слот уже удален или не существовал
        }

        RoomSlot slot = slotOpt.get();

        if ("CANCELLED".equals(slot.getStatus())) {
            log.warn("[{}] Slot already cancelled for requestId: {}", correlationId, requestId);
            return; // Идемпотентность
        }

        // Компенсация: уменьшаем timesBooked для CONFIRMED бронирований
        if ("CONFIRMED".equals(slot.getStatus())) {
            Room room = getRoomById(slot.getRoomId());
            room.setTimesBooked(Math.max(0, room.getTimesBooked() - 1));
            roomRepository.save(room);
            log.info("[{}] Decremented timesBooked for room: {} (now: {})",
                    correlationId, room.getId(), room.getTimesBooked());
        }

        slot.setStatus("CANCELLED");
        roomSlotRepository.save(slot);

        log.info("[{}] Slot released for requestId: {}", correlationId, requestId);
    }

    @Transactional
    public Room updateRoom(Long id, Room roomDetails) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Updating room id: {}", correlationId, id);
        Room room = getRoomById(id);
        room.setNumber(roomDetails.getNumber());
        room.setAvailable(roomDetails.getAvailable());
        room.setHotelId(roomDetails.getHotelId());
        return roomRepository.save(room);
    }

    @Transactional
    public void deleteRoom(Long id) {
        String correlationId = MDC.get("X-Correlation-Id");
        log.info("[{}] Deleting room id: {}", correlationId, id);
        Room room = getRoomById(id);
        roomRepository.delete(room);
    }

    private void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("Start date and end date must not be null");
        }
        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("Start date must be before end date");
        }
        if (startDate.isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Start date cannot be in the past");
        }
    }
}
