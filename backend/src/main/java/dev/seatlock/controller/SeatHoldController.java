package dev.seatlock.controller;

import dev.seatlock.dto.SeatHoldDto;
import dev.seatlock.exceptions.InvalidHoldIdException;
import dev.seatlock.service.SeatHoldService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/events/{eventId}/seats/{seatId}/holds")
@RequiredArgsConstructor
public class SeatHoldController {
    private final SeatHoldService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SeatHoldDto hold(@PathVariable Long eventId, @PathVariable Long seatId) {
        return service.hold(eventId, seatId);
    }

    @DeleteMapping("/{holdId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable Long eventId, @PathVariable Long seatId, @PathVariable String holdId) {
        service.release(eventId, seatId, parseHoldId(holdId));
    }

    private static UUID parseHoldId(String value) {
        try {
            UUID id = UUID.fromString(value);
            // UUID.fromString also accepts abbreviated groups such as "1-1-1-1-1".
            if (!id.toString().equalsIgnoreCase(value)) {
                throw new InvalidHoldIdException();
            }
            return id;
        } catch (IllegalArgumentException exception) {
            throw new InvalidHoldIdException();
        }
    }
}
