package dev.seatlock.exceptions;

public class SeatNotFoundException extends RuntimeException {
    public SeatNotFoundException() {
        super("Seat was not found for this event");
    }
}
