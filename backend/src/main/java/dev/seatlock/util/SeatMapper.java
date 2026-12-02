package dev.seatlock.util;

import dev.seatlock.dto.SeatDto;
import dev.seatlock.entity.Seat;

public class SeatMapper {
    private SeatMapper() {
    }

    public static SeatDto toDto(Seat seat) {
        SeatDto dto = new SeatDto();
        dto.setId(seat.getId());
        dto.setEventId(seat.getEventId());
        dto.setLabel(seat.getLabel());
        return dto;
    }

    public static Seat toEntity(SeatDto dto) {
        Seat seat = new Seat();
        seat.setId(dto.getId());
        seat.setEventId(dto.getEventId());
        seat.setLabel(dto.getLabel());
        return seat;
    }
}
