package dev.seatlock.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class SeatHoldSchemaIntegrationTest {
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        PGSimpleDataSource source = source("public");
        Flyway.configure().dataSource(source).load().migrate();
        jdbc = new JdbcTemplate(source);
    }

    @Test
    void freshInstallHasAllThreeMigrationsAndAvailableSeats() {
        assertEquals(List.of("1", "2", "3"), jdbc.queryForList("""
                SELECT version FROM flyway_schema_history
                WHERE success AND version IS NOT NULL ORDER BY installed_rank
                """, String.class));
        long seat = insertSeat(jdbc);
        assertTrue(jdbc.queryForObject("SELECT hold_id IS NULL AND hold_expires_at IS NULL FROM seats WHERE id = ?",
                Boolean.class, seat));
    }

    @Test
    void upgradingV2PreservesExistingEventAndSeatAndLeavesThemAvailable() {
        String schema = "hold_upgrade";
        PGSimpleDataSource source = source(schema);
        JdbcTemplate upgrade = new JdbcTemplate(source);
        Flyway.configure().dataSource(source).defaultSchema(schema).target("2").load().migrate();
        long seat = insertSeat(upgrade);
        long event = upgrade.queryForObject("SELECT event_id FROM seats WHERE id = ?", Long.class, seat);
        Flyway.configure().dataSource(source).defaultSchema(schema).load().migrate();
        var row = upgrade.queryForMap("SELECT event_id, label, hold_id, hold_expires_at FROM seats WHERE id = ?", seat);
        assertEquals(event, row.get("event_id"));
        assertEquals("A1", row.get("label"));
        assertNull(row.get("hold_id"));
        assertNull(row.get("hold_expires_at"));
        assertEquals("Migration fixture", upgrade.queryForObject("SELECT name FROM events WHERE id = ?", String.class, event));
        assertEquals(0, Flyway.configure().dataSource(source).defaultSchema(schema).load().migrate().migrationsExecuted);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "hold_id = '00000000-0000-0000-0000-000000000001'::uuid",
            "hold_expires_at = clock_timestamp()",
            "hold_id = '00000000-0000-0000-0000-000000000001'::uuid, hold_expires_at = 'infinity'::timestamptz"
    })
    void databaseRejectsInconsistentFields(String assignment) {
        long seat = insertSeat(jdbc);
        var error = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE seats SET " + assignment + " WHERE id = ?", seat));
        assertEquals("23514", ((java.sql.SQLException) error.getMostSpecificCause()).getSQLState());
        // Autocommit: a failed constraint does not abort any other test's transaction.
        assertTrue(jdbc.queryForObject("SELECT hold_id IS NULL AND hold_expires_at IS NULL FROM seats WHERE id = ?",
                Boolean.class, seat));
    }

    @Test
    void acceptsExpiredHoldsButRejectsSharingAnIdentifierBetweenSeats() {
        long first = insertSeat(jdbc);
        long second = insertSeat(jdbc);
        UUID id = UUID.randomUUID();
        jdbc.update("UPDATE seats SET hold_id = ?, hold_expires_at = clock_timestamp() - INTERVAL '1 second' WHERE id = ?",
                id, first);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE seats SET hold_id = ?, hold_expires_at = clock_timestamp() WHERE id = ?", id, second));
        assertEquals(id, jdbc.queryForObject("SELECT hold_id FROM seats WHERE id = ?", UUID.class, first));
    }

    private static PGSimpleDataSource source(String schema) {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        source.setCurrentSchema(schema);
        return source;
    }

    private static long insertSeat(JdbcTemplate database) {
        long event = database.queryForObject("""
                INSERT INTO events(name, starts_at) VALUES ('Migration fixture', clock_timestamp()) RETURNING id
                """, Long.class);
        return database.queryForObject("INSERT INTO seats(event_id, label) VALUES (?, 'A1') RETURNING id", Long.class, event);
    }
}
