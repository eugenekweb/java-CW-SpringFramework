package com.example.booking.mapper;

import com.example.booking.entity.Booking;
import com.example.shared.dto.BookingDto;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface BookingMapper {

    @Mapping(target = "userId", source = "userId")
    @Mapping(target = "roomId", source = "roomId")
    @Mapping(target = "startDate", source = "startDate")
    @Mapping(target = "endDate", source = "endDate")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "createdAt", source = "createdAt")
    BookingDto toDto(Booking booking);

    @Mapping(target = "userId", source = "userId")
    @Mapping(target = "roomId", source = "roomId")
    @Mapping(target = "startDate", source = "startDate")
    @Mapping(target = "endDate", source = "endDate")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "createdAt", source = "createdAt")
    Booking toEntity(BookingDto bookingDto);
}
