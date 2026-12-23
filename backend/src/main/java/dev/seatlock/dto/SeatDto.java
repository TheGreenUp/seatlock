package dev.seatlock.dto;

import lombok.Data;

@Data
public class SeatDto {
    private Long id;
    private String label;
    private SeatStatus status;
}
