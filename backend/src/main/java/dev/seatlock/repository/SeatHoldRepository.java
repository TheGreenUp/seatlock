package dev.seatlock.repository;

import dev.seatlock.dto.SeatDto;
import dev.seatlock.dto.SeatHoldDto;
import dev.seatlock.dto.SeatStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class SeatHoldRepository {
    private final JdbcTemplate jdbc;

    public List<SeatDto> findInventory(long eventId) {
        return jdbc.query("""
                SELECT id, label,
                       CASE WHEN hold_expires_at > statement_timestamp() THEN 'HELD'
                            ELSE 'AVAILABLE' END AS status
                FROM seats WHERE event_id = ? ORDER BY id ASC
                """, (row, index) -> {
            SeatDto dto = new SeatDto();
            dto.setId(row.getLong("id"));
            dto.setLabel(row.getString("label"));
            dto.setStatus(SeatStatus.valueOf(row.getString("status")));
            return dto;
        }, eventId);
    }

    public boolean lockSeat(long eventId, long seatId) {
        return !jdbc.queryForList("""
                SELECT id FROM seats WHERE event_id = ? AND id = ? FOR UPDATE
                """, Long.class, eventId, seatId).isEmpty();
    }

    // The Optional describes the seat's existence; a null holdId describes a free seat.
    public Optional<LockedSeat> findSeatHoldForUpdate(long eventId, long seatId) {
        return jdbc.query("""
                SELECT hold_id FROM seats WHERE event_id = ? AND id = ? FOR UPDATE
                """, (row, index) -> new LockedSeat(row.getObject("hold_id", UUID.class)), eventId, seatId)
                .stream().findFirst();
    }

    // Must run in the same transaction as findSeatHoldForUpdate.
    public int clearMatchingHold(long eventId, long seatId, UUID holdId) {
        return jdbc.update("""
                UPDATE seats SET hold_id = NULL, hold_expires_at = NULL
                WHERE event_id = ? AND id = ? AND hold_id = ?
                """, eventId, seatId, holdId);
    }

    public record LockedSeat(UUID holdId) {
    }

    // Called after lockSeat in the SAME transaction. Time is sampled after any lock wait.
    public Optional<SeatHoldDto> acquireIfAvailable(long eventId, long seatId, UUID holdId) {
        return jdbc.query("""
                WITH db_time AS MATERIALIZED (SELECT clock_timestamp() AS now)
                UPDATE seats AS seat
                SET hold_id = ?, hold_expires_at = db_time.now + INTERVAL '5 minutes'
                FROM db_time
                WHERE seat.event_id = ? AND seat.id = ?
                  AND (seat.hold_expires_at IS NULL OR seat.hold_expires_at <= db_time.now)
                RETURNING seat.hold_id, seat.hold_expires_at
                """, (row, index) -> new SeatHoldDto(
                row.getObject("hold_id", UUID.class),
                row.getTimestamp("hold_expires_at").toInstant()), holdId, eventId, seatId)
                .stream().findFirst();
    }
}
