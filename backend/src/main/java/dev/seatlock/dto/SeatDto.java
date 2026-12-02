package dev.seatlock.dto;

import lombok.Data;

@Data
public class SeatDto {
    public Long id;
    private Long eventId;
    private String label;
}
