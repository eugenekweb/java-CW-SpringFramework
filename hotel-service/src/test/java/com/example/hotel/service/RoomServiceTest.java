package com.example.hotel.service;

import com.example.hotel.entity.Room;
import com.example.hotel.entity.RoomSlot;
import com.example.hotel.repository.IdempotencyRecordRepository;
import com.example.hotel.repository.RoomRepository;
import com.example.hotel.repository.RoomSlotRepository;
import com.example.shared.exception.ConflictException;
import com.example.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RoomServiceTest {

    @Mock
    private RoomRepository roomRepository;

    @Mock
    private RoomSlotRepository roomSlotRepository;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @InjectMocks
    private RoomService roomService;

    private Room testRoom;
    private LocalDate startDate;
    private LocalDate endDate;

    @BeforeEach
    void setUp() {
        testRoom = new Room(1L, 1L, "101", true, 0);
        startDate = LocalDate.now().plusDays(1);
        endDate = LocalDate.now().plusDays(3);
    }

    @Test
    void getRecommendedRooms_shouldReturnSortedByTimesBooked() {
        Room room1 = new Room(1L, 1L, "101", true, 5);
        Room room2 = new Room(2L, 1L, "102", true, 2);
        Room room3 = new Room(3L, 1L, "103", true, 2);
        
        Pageable pageable = PageRequest.of(0, 20);
        Page<Room> roomsPage = new PageImpl<>(List.of(room2, room3, room1));

        when(roomRepository.findRecommendedRooms(any(), any(), eq(pageable)))
                .thenReturn(roomsPage);

        Page<Room> result = roomService.getRecommendedRooms(startDate, endDate, pageable);

        assertEquals(3, result.getContent().size());
        assertEquals(2, result.getContent().get(0).getTimesBooked());
        assertEquals(2, result.getContent().get(1).getTimesBooked());
        assertEquals(5, result.getContent().get(2).getTimesBooked());
    }

    @Test
    void confirmAvailability_withNoConflicts_shouldCreatePendingSlot() {
        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(roomRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(testRoom));
        when(roomSlotRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(roomSlotRepository.findConflictingSlots(anyLong(), any(), any()))
                .thenReturn(Collections.emptyList());

        assertDoesNotThrow(() -> 
            roomService.confirmAvailability(1L, startDate, endDate, "req-123"));

        verify(roomSlotRepository).save(argThat(slot ->
                slot.getRoomId().equals(1L) &&
                slot.getStatus().equals("PENDING") &&
                slot.getRequestId().equals("req-123")
        ));
    }

    @Test
    void confirmAvailability_withConflict_shouldThrowException() {
        RoomSlot conflictingSlot = new RoomSlot(1L, 1L, startDate, endDate, "req-old", 
                "CONFIRMED", LocalDateTime.now());

        when(idempotencyRecordRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(roomRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(testRoom));
        when(roomSlotRepository.findByRequestId(anyString())).thenReturn(Optional.empty());
        when(roomSlotRepository.findConflictingSlots(anyLong(), any(), any()))
                .thenReturn(List.of(conflictingSlot));

        assertThrows(ConflictException.class, () ->
                roomService.confirmAvailability(1L, startDate, endDate, "req-123"));
    }

    @Test
    void confirmBooking_shouldUpdateStatusAndIncrementCounter() {
        RoomSlot slot = new RoomSlot(1L, 1L, startDate, endDate, "req-123", 
                "PENDING", LocalDateTime.now());

        when(roomSlotRepository.findByRequestId("req-123")).thenReturn(Optional.of(slot));
        when(roomRepository.findById(1L)).thenReturn(Optional.of(testRoom));

        roomService.confirmBooking("req-123");

        assertEquals("CONFIRMED", slot.getStatus());
        assertEquals(1, testRoom.getTimesBooked());
        verify(roomSlotRepository).save(slot);
        verify(roomRepository).save(testRoom);
    }

    @Test
    void releaseSlot_shouldCancelSlot() {
        RoomSlot slot = new RoomSlot(1L, 1L, startDate, endDate, "req-123", 
                "PENDING", LocalDateTime.now());

        when(roomSlotRepository.findByRequestId("req-123")).thenReturn(Optional.of(slot));

        roomService.releaseSlot("req-123");

        assertEquals("CANCELLED", slot.getStatus());
        verify(roomSlotRepository).save(slot);
    }

    @Test
    void releaseSlot_idempotent_shouldNotFailIfAlreadyCancelled() {
        RoomSlot slot = new RoomSlot(1L, 1L, startDate, endDate, "req-123", 
                "CANCELLED", LocalDateTime.now());

        when(roomSlotRepository.findByRequestId("req-123")).thenReturn(Optional.of(slot));

        assertDoesNotThrow(() -> roomService.releaseSlot("req-123"));
        verify(roomSlotRepository, never()).save(any());
    }

    @Test
    void getRoomById_notFound_shouldThrowException() {
        when(roomRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> roomService.getRoomById(999L));
    }
}

