package com.example.hotel.mapper;

import com.example.hotel.entity.Room;
import com.example.shared.dto.RoomDto;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface RoomMapper {
    RoomDto toDto(Room room);
    Room toEntity(RoomDto roomDto);
    List<RoomDto> toDtoList(List<Room> rooms);
}

