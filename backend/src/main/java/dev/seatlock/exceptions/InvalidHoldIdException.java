package dev.seatlock.exceptions;

public class InvalidHoldIdException extends RuntimeException {
    public InvalidHoldIdException() {
        super("Hold ID must be a UUID");
    }
}
