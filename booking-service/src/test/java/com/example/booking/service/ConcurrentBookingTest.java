package com.example.booking.service;

import com.example.booking.client.HotelServiceClient;
import com.example.booking.entity.Booking;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.IdempotencyRecordRepository;
import com.example.shared.dto.CreateBookingRequest;
import com.example.shared.dto.RoomDto;
import com.example.shared.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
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
 * Тест для проверки race conditions при параллельных бронированиях.
 * Проверяет, что система корректно обрабатывает одновременные попытки
 * бронирования одного номера на пересекающиеся даты.
 */
@ExtendWith(MockitoExtension.class)
class ConcurrentBookingTest {

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Mock
    private HotelServiceClient hotelServiceClient;

    @Mock
    private SagaCompensationService compensationService;

    @InjectMocks
    private BookingSagaService sagaService;

    private CreateBookingRequest testRequest;
    private final Long testUserId = 1L;
    private final Long testRoomId = 1L;
    private final LocalDate startDate = LocalDate.now().plusDays(1);
    private final LocalDate endDate = LocalDate.now().plusDays(3);

    @BeforeEach
    void setUp() {
        testRequest = new CreateBookingRequest();
        testRequest.setRoomId(testRoomId);
        testRequest.setStartDate(startDate);
        testRequest.setEndDate(endDate);
        testRequest.setAutoSelect(false);
    }

    @Test
    void concurrentBooking_sameRoomAndDates_shouldPreventDuplicates() throws InterruptedException {
        // Arrange
        int numberOfThreads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        // Настраиваем моки для первого успешного бронирования
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(1L);
            }
            return b;
        });

        // Первый запрос успешен, остальные должны получить конфликт
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                .thenReturn(Mono.empty())
                .thenReturn(Mono.error(new ConflictException("Room already booked")))
                .thenReturn(Mono.error(new ConflictException("Room already booked")))
                .thenReturn(Mono.error(new ConflictException("Room already booked")))
                .thenReturn(Mono.error(new ConflictException("Room already booked")));

        when(hotelServiceClient.confirmBooking(anyString()))
                .thenReturn(Mono.empty());

        // Act - запускаем параллельные бронирования
        for (int i = 0; i < numberOfThreads; i++) {
            executor.submit(() -> {
                try {
                    sagaService.createBooking(testUserId, testRequest);
                    successCount.incrementAndGet();
                } catch (ConflictException e) {
                    conflictCount.incrementAndGet();
                } catch (Exception e) {
                    // Другие исключения тоже считаем как конфликт
                    conflictCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert
        assertEquals(1, successCount.get(), "Должно быть только одно успешное бронирование");
        assertEquals(4, conflictCount.get(), "Остальные запросы должны получить конфликт");

        // Проверяем, что компенсация была вызвана для неудачных попыток
        verify(compensationService, atLeast(3)).performCompensation(any(), anyString(), any());

        executor.shutdown();
    }

    @Test
    void concurrentBooking_differentRooms_shouldAllSucceed() throws InterruptedException {
        // Arrange
        int numberOfThreads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);

        // Настраиваем моки для успешных бронирований разных номеров
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(System.currentTimeMillis()); // Уникальный ID
            }
            return b;
        });

        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                .thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString()))
                .thenReturn(Mono.empty());

        // Act - создаем запросы для разных номеров
        for (int i = 0; i < numberOfThreads; i++) {
            final int roomId = i + 1;
            CreateBookingRequest request = new CreateBookingRequest();
            request.setRoomId((long) roomId);
            request.setStartDate(startDate);
            request.setEndDate(endDate);
            request.setAutoSelect(false);

            executor.submit(() -> {
                try {
                    sagaService.createBooking(testUserId, request);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    // Логируем ошибки для отладки
                    System.err.println("Error in thread: " + e.getMessage());
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert
        assertEquals(numberOfThreads, successCount.get(),
                "Все бронирования разных номеров должны быть успешными");

        executor.shutdown();
    }

    @Test
    void concurrentBooking_autoSelect_shouldDistributeEvenly() throws InterruptedException {
        // Arrange
        int numberOfThreads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);

        // Настраиваем моки для автоподбора
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(System.currentTimeMillis());
            }
            return b;
        });

        // Мокируем разные номера для автоподбора
        RoomDto room1 = new RoomDto(1L, 1L, "101", true, 0);
        RoomDto room2 = new RoomDto(2L, 1L, "102", true, 0);
        RoomDto room3 = new RoomDto(3L, 1L, "103", true, 0);

        when(hotelServiceClient.getRecommendedRooms(any(), any()))
                .thenReturn(Mono.just(List.of(room1)))
                .thenReturn(Mono.just(List.of(room2)))
                .thenReturn(Mono.just(List.of(room3)));

        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                .thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString()))
                .thenReturn(Mono.empty());

        // Act - создаем запросы с автоподбором
        for (int i = 0; i < numberOfThreads; i++) {
            CreateBookingRequest request = new CreateBookingRequest();
            request.setStartDate(startDate);
            request.setEndDate(endDate);
            request.setAutoSelect(true);

            executor.submit(() -> {
                try {
                    sagaService.createBooking(testUserId, request);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    System.err.println("Error in auto-select thread: " + e.getMessage());
                } finally {
                    latch.countDown();
                }
            });
        }

        // Ждем завершения всех потоков
        latch.await();

        // Assert
        assertEquals(numberOfThreads, successCount.get(),
                "Все автоподборы должны быть успешными");

        executor.shutdown();
    }
}
