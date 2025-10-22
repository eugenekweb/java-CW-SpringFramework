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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingSagaServiceTest {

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

    @BeforeEach
    void setUp() {
        testRequest = new CreateBookingRequest();
        testRequest.setRoomId(1L);
        testRequest.setStartDate(LocalDate.now().plusDays(1));
        testRequest.setEndDate(LocalDate.now().plusDays(3));
        testRequest.setAutoSelect(false);
    }

    @Test
    void createBooking_success_shouldReturnConfirmedBooking() {
        // Arrange
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(1L);
            }
            return b;
        });

        // Mock HotelServiceClient для успешных вызовов
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString())).thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString())).thenReturn(Mono.empty());

        // Act
        Booking result = sagaService.createBooking(1L, testRequest);

        // Assert
        assertNotNull(result);
        assertEquals("CONFIRMED", result.getStatus());
        assertEquals(1L, result.getRoomId());
        assertNotNull(result.getCorrelationId());

        verify(bookingRepository, atLeastOnce()).save(any(Booking.class));
        verify(idempotencyRecordRepository, atLeast(2)).save(any());
    }

    @Test
    void createBooking_hotelServiceFailure_shouldCompensateAndCancel() {
        // Arrange
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(1L);
            }
            return b;
        });

        // Mock HotelServiceClient: confirm-availability успех, confirm-booking ошибка
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString())).thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString()))
                .thenReturn(Mono.error(new RuntimeException("Hotel service error")));

        // Act & Assert
        assertThrows(ConflictException.class, () -> sagaService.createBooking(1L, testRequest));

        // Проверяем, что была вызвана компенсация
        verify(compensationService, times(1)).performCompensation(any(), anyString(), any());
    }

    @Test
    void createBooking_autoSelect_shouldSelectRoom() {
        // Arrange
        testRequest.setAutoSelect(true);
        testRequest.setRoomId(null);

        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(1L);
            }
            return b;
        });

        // Mock HotelServiceClient для получения рекомендованных номеров
        RoomDto roomDto = new RoomDto(2L, 1L, "101", true, 0);
        when(hotelServiceClient.getRecommendedRooms(any(), any())).thenReturn(Mono.just(List.of(roomDto)));
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString())).thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString())).thenReturn(Mono.empty());

        // Act
        Booking result = sagaService.createBooking(1L, testRequest);

        // Assert
        assertNotNull(result);
        assertEquals("CONFIRMED", result.getStatus());
        assertEquals(2L, result.getRoomId()); // Выбранный автоматически номер
    }

    @Test
    void createBooking_conflictingBookings_shouldRejectSecond() {
        // Arrange - первое бронирование
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(idempotencyRecordRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(invocation -> {
            Booking b = invocation.getArgument(0);
            if (b.getId() == null) {
                b.setId(1L);
            }
            return b;
        });

        // Mock первого успешного бронирования
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString())).thenReturn(Mono.empty());
        when(hotelServiceClient.confirmBooking(anyString())).thenReturn(Mono.empty());

        // Act - первое бронирование успешно
        Booking first = sagaService.createBooking(1L, testRequest);
        assertNotNull(first);
        assertEquals("CONFIRMED", first.getStatus());

        // Arrange - второе бронирование того же номера на те же даты должно упасть
        when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                .thenReturn(Mono.error(new ConflictException("Room already booked")));

        // Act & Assert - второе бронирование должно вернуть ConflictException
        assertThrows(ConflictException.class, () -> sagaService.createBooking(2L, testRequest));

        // Проверяем компенсацию
        verify(compensationService, times(1)).performCompensation(any(), anyString(), any());
    }
}
