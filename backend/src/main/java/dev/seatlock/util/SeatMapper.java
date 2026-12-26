package dev.seatlock.util;

import dev.seatlock.dto.SeatDto;
import dev.seatlock.dto.SeatStatus;
import dev.seatlock.entity.Seat;

import java.util.Objects;

public class SeatMapper {
    private SeatMapper() {
    }

    public static SeatDto toDto(Seat seat, SeatStatus status) {
        SeatDto dto = new SeatDto();
        dto.setId(seat.getId());
        dto.setLabel(seat.getLabel());
        dto.setStatus(Objects.requireNonNull(status, "status"));
        return dto;
    }

    public static Seat toEntity(SeatDto dto) {
        Seat seat = new Seat();
        seat.setId(dto.getId());
        seat.setLabel(dto.getLabel());
        return seat;
    }
}
