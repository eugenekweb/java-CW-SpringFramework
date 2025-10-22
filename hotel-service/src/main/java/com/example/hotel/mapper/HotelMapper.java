package com.example.hotel.mapper;

import com.example.hotel.entity.Hotel;
import com.example.shared.dto.HotelDto;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface HotelMapper {
    HotelDto toDto(Hotel hotel);
    Hotel toEntity(HotelDto hotelDto);
    List<HotelDto> toDtoList(List<Hotel> hotels);
}

