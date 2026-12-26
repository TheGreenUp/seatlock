package dev.seatlock.exceptions;

public class SeatHeldException extends RuntimeException {
    public SeatHeldException() {
        super("Seat is currently held");
    }
}
