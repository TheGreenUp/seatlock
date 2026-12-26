package dev.seatlock.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalControllerAdvice {

    private static final ApiErrorResponse INVALID_EVENT_ID = new ApiErrorResponse(
            HttpStatus.BAD_REQUEST.value(),
            "INVALID_EVENT_ID",
            "Event ID must be a positive number"
    );

    private static final ApiErrorResponse EVENT_NOT_FOUND = new ApiErrorResponse(
            HttpStatus.NOT_FOUND.value(),
            "EVENT_NOT_FOUND",
            "Event was not found"
    );

    @ExceptionHandler(InvalidEventIdException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidEventId() {
        return ResponseEntity.badRequest().body(INVALID_EVENT_ID);
    }

    @ExceptionHandler(EventNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleEventNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(EVENT_NOT_FOUND);
    }

    @ExceptionHandler(InvalidSeatIdException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidSeatId() {
        return ResponseEntity.badRequest().body(new ApiErrorResponse(
                400, "INVALID_SEAT_ID", "Seat ID must be a positive number"));
    }

    @ExceptionHandler(SeatNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleSeatNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiErrorResponse(
                404, "SEAT_NOT_FOUND", "Seat was not found for this event"));
    }

    @ExceptionHandler(SeatHeldException.class)
    public ResponseEntity<ApiErrorResponse> handleSeatHeld() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiErrorResponse(
                409, "SEAT_HELD", "Seat is currently held"));
    }

    @ExceptionHandler(InvalidHoldIdException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidHoldId() {
        return ResponseEntity.badRequest().body(new ApiErrorResponse(
                400, "INVALID_HOLD_ID", "Hold ID must be a UUID"));
    }

    @ExceptionHandler(HoldMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleHoldMismatch() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiErrorResponse(
                409, "HOLD_MISMATCH", "Seat has a different hold"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        if ("eventId".equals(exception.getName())) {
            return ResponseEntity.badRequest().body(INVALID_EVENT_ID);
        }

        if ("seatId".equals(exception.getName())) {
            return handleInvalidSeatId();
        }
        ApiErrorResponse response = new ApiErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "INVALID_REQUEST",
                "Request contains an invalid value"
        );
        return ResponseEntity.badRequest().body(response);
    }
}
