package com.example.hotel.service;

import com.example.hotel.entity.Room;
import com.example.hotel.entity.RoomSlot;
import com.example.hotel.repository.RoomRepository;
import com.example.hotel.repository.RoomSlotRepository;
import com.example.hotel.repository.IdempotencyRecordRepository;
import com.example.shared.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Простые unit-тесты для проверки race conditions в RoomService.
 * Фокусируется на основных сценариях без сложной логики.
 */
@ExtendWith(MockitoExtension.class)
class SimpleConcurrentTest {

    @Mock
    private RoomRepository roomRepository;

    @Mock
    private RoomSlotRepository roomSlotRepository;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @InjectMocks
    private RoomService roomService;

    private Room testRoom;
    private final LocalDate startDate = LocalDate.now().plusDays(1);
    private final LocalDate endDate = LocalDate.now().plusDays(3);

    @BeforeEach
    void setUp() {
        testRoom = new Room();
        testRoom.setId(1L);
        testRoom.setHotelId(1L);
        testRoom.setNumber("101");
        testRoom.setAvailable(true);
        testRoom.setTimesBooked(0);
    }

    @Test
    void concurrentConfirmAvailability_sameRoom_shouldPreventDuplicates() throws InterruptedException {
        // Arrange
        int numberOfThreads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        // Настраиваем моки - первый запрос успешен, остальные конфликтуют
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(roomRepository.findByIdForUpdate(anyLong())).thenReturn(Optional.of(testRoom));
        when(roomSlotRepository.findByRequestId(anyString())).thenReturn(Optional.empty());

        // Первый запрос без конфликтов, остальные с конфликтами
        when(roomSlotRepository.findConflictingSlots(anyLong(), any(), any()))
                .thenReturn(Collections.emptyList()) // Первый запрос успешен
                .thenReturn(List.of(new RoomSlot())) // Остальные конфликтуют
                .thenReturn(List.of(new RoomSlot()));

        // Act - запускаем параллельные подтверждения
        for (int i = 0; i < numberOfThreads; i++) {
            final String requestId = "request-" + i;
            executor.submit(() -> {
                try {
                    roomService.confirmAvailability(testRoom.getId(), startDate, endDate, requestId);
                    successCount.incrementAndGet();
                } catch (ConflictException e) {
                    conflictCount.incrementAndGet();
                } catch (Exception e) {
                    conflictCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert
        assertEquals(1, successCount.get(), "Должно быть только одно успешное подтверждение");
        assertEquals(2, conflictCount.get(), "Остальные запросы должны получить конфликт");

        executor.shutdown();
    }

    @Test
    void concurrentConfirmBooking_shouldBeIdempotent() throws InterruptedException {
        // Arrange - создаем слот
        RoomSlot slot = new RoomSlot();
        slot.setId(1L);
        slot.setRoomId(testRoom.getId());
        slot.setStartDate(startDate);
        slot.setEndDate(endDate);
        slot.setRequestId("test-request");
        slot.setStatus("PENDING");
        slot.setCreatedAt(LocalDateTime.now());

        // Настраиваем моки
        when(roomSlotRepository.findByRequestId("test-request")).thenReturn(Optional.of(slot));
        when(roomRepository.findById(testRoom.getId())).thenReturn(Optional.of(testRoom));

        int numberOfThreads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);

        // Act - запускаем параллельные подтверждения
        for (int i = 0; i < numberOfThreads; i++) {
            executor.submit(() -> {
                try {
                    roomService.confirmBooking("test-request");
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    System.err.println("Error: " + e.getMessage());
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert - все операции должны быть успешными (идемпотентность)
        assertEquals(numberOfThreads, successCount.get(),
                "Все операции должны быть успешными благодаря идемпотентности");

        executor.shutdown();
    }

    @Test
    void concurrentReleaseSlot_shouldBeIdempotent() throws InterruptedException {
        // Arrange - создаем слот
        RoomSlot slot = new RoomSlot();
        slot.setId(1L);
        slot.setRoomId(testRoom.getId());
        slot.setStartDate(startDate);
        slot.setEndDate(endDate);
        slot.setRequestId("test-request");
        slot.setStatus("PENDING");
        slot.setCreatedAt(LocalDateTime.now());

        // Настраиваем моки
        when(roomSlotRepository.findByRequestId("test-request")).thenReturn(Optional.of(slot));

        int numberOfThreads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);

        // Act - запускаем параллельные освобождения
        for (int i = 0; i < numberOfThreads; i++) {
            executor.submit(() -> {
                try {
                    roomService.releaseSlot("test-request");
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    System.err.println("Error: " + e.getMessage());
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert - все операции должны быть успешными (идемпотентность)
        assertEquals(numberOfThreads, successCount.get(),
                "Все операции должны быть успешными благодаря идемпотентности");

        executor.shutdown();
    }

    @Test
    void confirmAvailability_withConflict_shouldThrowException() {
        // Arrange - создаем конфликтующий слот
        RoomSlot conflictingSlot = new RoomSlot();
        conflictingSlot.setId(1L);
        conflictingSlot.setRoomId(testRoom.getId());
        conflictingSlot.setStartDate(startDate);
        conflictingSlot.setEndDate(endDate);
        conflictingSlot.setRequestId("conflict-request");
        conflictingSlot.setStatus("CONFIRMED");
        conflictingSlot.setCreatedAt(LocalDateTime.now());

        // Настраиваем моки
        when(idempotencyRecordRepository.findByRequestId("new-request")).thenReturn(Optional.empty());
        when(roomRepository.findByIdForUpdate(testRoom.getId())).thenReturn(Optional.of(testRoom));
        when(roomSlotRepository.findByRequestId("new-request")).thenReturn(Optional.empty());
        when(roomSlotRepository.findConflictingSlots(testRoom.getId(), startDate, endDate))
                .thenReturn(List.of(conflictingSlot));

        // Act & Assert
        assertThrows(ConflictException.class,
                () -> roomService.confirmAvailability(testRoom.getId(), startDate, endDate, "new-request"));
    }

    @Test
    void confirmBooking_withNonExistentSlot_shouldThrowException() {
        // Arrange - слот не существует
        when(roomSlotRepository.findByRequestId("non-existent")).thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(Exception.class, () -> roomService.confirmBooking("non-existent"));
    }

    @Test
    void releaseSlot_withNonExistentSlot_shouldBeIdempotent() {
        // Arrange - слот не существует
        when(roomSlotRepository.findByRequestId("non-existent")).thenReturn(Optional.empty());

        // Act & Assert - метод должен работать без исключений (идемпотентность)
        assertDoesNotThrow(() -> roomService.releaseSlot("non-existent"));
    }
}
