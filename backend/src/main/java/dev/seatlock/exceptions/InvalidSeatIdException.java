package dev.seatlock.exceptions;

public class InvalidSeatIdException extends RuntimeException {
    public InvalidSeatIdException() {
        super("Seat ID must be a positive number");
    }
}
