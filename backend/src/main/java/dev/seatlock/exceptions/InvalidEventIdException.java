package dev.seatlock.exceptions;

public class InvalidEventIdException extends RuntimeException {

    public InvalidEventIdException() {
        super("Event ID must be a positive number");
    }
}
