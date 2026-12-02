package dev.seatlock.exceptions;

public record ApiErrorResponse(int status, String code, String message) {
}
