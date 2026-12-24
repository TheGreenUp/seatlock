package dev.seatlock.controller;

import dev.seatlock.dto.SeatHoldDto;
import dev.seatlock.service.SeatHoldService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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
}
