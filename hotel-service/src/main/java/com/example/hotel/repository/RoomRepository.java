package com.example.hotel.repository;

import com.example.hotel.entity.Room;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface RoomRepository extends JpaRepository<Room, Long> {
    
    @Query("SELECT r FROM Room r WHERE r.available = true " +
           "AND r.id NOT IN " +
           "(SELECT rs.roomId FROM RoomSlot rs WHERE rs.status IN ('PENDING', 'CONFIRMED') " +
           "AND rs.startDate < :endDate AND rs.endDate > :startDate)")
    Page<Room> findAvailableRooms(@Param("startDate") LocalDate startDate, 
                                   @Param("endDate") LocalDate endDate,
                                   Pageable pageable);
    
    @Query("SELECT r FROM Room r WHERE r.available = true " +
           "AND r.id NOT IN " +
           "(SELECT rs.roomId FROM RoomSlot rs WHERE rs.status IN ('PENDING', 'CONFIRMED') " +
           "AND rs.startDate < :endDate AND rs.endDate > :startDate) " +
           "ORDER BY r.timesBooked ASC, r.id ASC")
    Page<Room> findRecommendedRooms(@Param("startDate") LocalDate startDate,
                                     @Param("endDate") LocalDate endDate,
                                     Pageable pageable);
    
    @Query("SELECT r FROM Room r WHERE r.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Room> findByIdForUpdate(@Param("id") Long id);
}

