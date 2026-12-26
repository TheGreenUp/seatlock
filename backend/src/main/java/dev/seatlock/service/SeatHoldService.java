package dev.seatlock.service;

import dev.seatlock.dto.SeatHoldDto;
import dev.seatlock.exceptions.InvalidEventIdException;
import dev.seatlock.exceptions.InvalidSeatIdException;
import dev.seatlock.exceptions.InvalidHoldIdException;
import dev.seatlock.exceptions.HoldMismatchException;
import dev.seatlock.exceptions.SeatHeldException;
import dev.seatlock.exceptions.SeatNotFoundException;
import dev.seatlock.repository.SeatHoldRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SeatHoldService {
    private final SeatHoldRepository repository;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SeatHoldDto hold(Long eventId, Long seatId) {
        validateIds(eventId, seatId);
        if (!repository.lockSeat(eventId, seatId)) {
            throw new SeatNotFoundException();
        }
        return repository.acquireIfAvailable(eventId, seatId, UUID.randomUUID())
                .orElseThrow(SeatHeldException::new);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void release(Long eventId, Long seatId, UUID holdId) {
        validateIds(eventId, seatId);
        if (holdId == null) {
            throw new InvalidHoldIdException();
        }
        var seat = repository.findSeatHoldForUpdate(eventId, seatId)
                .orElseThrow(SeatNotFoundException::new);
        if (seat.holdId() == null) {
            return; // Already released: a retry is a successful no-op.
        }
        if (!seat.holdId().equals(holdId)) {
            throw new HoldMismatchException();
        }
        if (repository.clearMatchingHold(eventId, seatId, holdId) != 1) {
            throw new HoldMismatchException();
        }
    }

    private static void validateIds(Long eventId, Long seatId) {
        if (eventId == null || eventId <= 0) {
            throw new InvalidEventIdException();
        }
        if (seatId == null || seatId <= 0) {
            throw new InvalidSeatIdException();
        }
    }
}
