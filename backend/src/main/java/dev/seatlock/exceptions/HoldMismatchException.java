package dev.seatlock.exceptions;

public class HoldMismatchException extends RuntimeException {
    public HoldMismatchException() {
        super("Seat has a different hold");
    }
}
