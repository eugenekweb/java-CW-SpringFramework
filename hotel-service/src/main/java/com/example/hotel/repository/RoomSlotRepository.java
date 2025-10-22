package com.example.hotel.repository;

import com.example.hotel.entity.RoomSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface RoomSlotRepository extends JpaRepository<RoomSlot, Long> {
    
    Optional<RoomSlot> findByRequestId(String requestId);
    
    @Query("SELECT rs FROM RoomSlot rs WHERE rs.roomId = :roomId " +
           "AND rs.status IN ('PENDING', 'CONFIRMED') " +
           "AND rs.startDate < :endDate AND rs.endDate > :startDate")
    List<RoomSlot> findConflictingSlots(@Param("roomId") Long roomId,
                                        @Param("startDate") LocalDate startDate,
                                        @Param("endDate") LocalDate endDate);
    
    List<RoomSlot> findByRoomIdAndStatus(Long roomId, String status);
}

