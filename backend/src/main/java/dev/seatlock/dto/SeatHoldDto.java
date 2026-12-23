package dev.seatlock.dto;

import java.time.Instant;
import java.util.UUID;

public record SeatHoldDto(UUID holdId, Instant expiresAt) {
}
