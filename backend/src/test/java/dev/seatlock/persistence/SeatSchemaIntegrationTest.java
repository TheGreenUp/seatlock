package dev.seatlock.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class SeatSchemaIntegrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateEmptyDatabase() {
        PGSimpleDataSource dataSource = dataSourceFor("public");
        flywayFor(dataSource, "public").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void createsEventsAndSeatsOnAnEmptyDatabase() {
        assertTrue(tableExists(jdbc, "public.events"));
        assertTrue(tableExists(jdbc, "public.seats"));
        assertEquals(List.of("1", "2", "3"), jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank",
                String.class));
    }

    @Test
    void upgradesFromV1WithoutLosingExistingEvents() {
        // Отдельная схема позволяет задать версию V1 независимо от базы, уже обновлённой до V2.
        String schema = "seats_upgrade";
        PGSimpleDataSource dataSource = dataSourceFor(schema);
        JdbcTemplate upgradeJdbc = new JdbcTemplate(dataSource);
        flywayFor(dataSource, schema).target("1").load().migrate();
        assertFalse(tableExists(upgradeJdbc, "seats_upgrade.seats"));
        long eventId = insertEvent(upgradeJdbc, "Event created under V1");
        flywayFor(dataSource, schema).load().migrate();
        assertTrue(tableExists(upgradeJdbc, "seats_upgrade.seats"));
        assertEquals("Event created under V1", upgradeJdbc.queryForObject(
                "SELECT name FROM events WHERE id = ?", String.class, eventId));
        assertNotNull(insertSeat(upgradeJdbc, eventId, "A1"));
    }

    @Test
    void generatesSeatIdAndStoresItsEventAndLabel() {
        long eventId = insertEvent(jdbc, "Event with a seat");
        long seatId = insertSeat(jdbc, eventId, "A1");
        var seat = jdbc.queryForMap("SELECT id, event_id, label FROM seats WHERE id = ?", seatId);
        assertEquals(seatId, seat.get("id"));
        assertEquals(eventId, seat.get("event_id"));
        assertEquals("A1", seat.get("label"));
    }

    @Test
    void rejectsNullEventId() {
        assertSqlState("23502", () -> insertSeat(jdbc, null, "A1"));
    }

    @Test
    void rejectsUnknownEventId() {
        assertSqlState("23503", () -> insertSeat(jdbc, -1L, "A1"));
    }

    @Test
    void rejectsNullLabel() {
        long eventId = insertEvent(jdbc, "Event for null label");
        assertSqlState("23502", () -> insertSeat(jdbc, eventId, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\r\n"})
    void rejectsBlankLabel(String label) {
        long eventId = insertEvent(jdbc, "Event for blank label");
        assertSqlState("23514", () -> insertSeat(jdbc, eventId, label));
    }

    @Test
    void rejectsRepeatedLabelWithinOneEvent() {
        long eventId = insertEvent(jdbc, "Event for duplicate label");
        insertSeat(jdbc, eventId, "A1");
        assertSqlState("23505", () -> insertSeat(jdbc, eventId, "A1"));
    }

    @Test
    void acceptsSameLabelForDifferentEvents() {
        long firstEvent = insertEvent(jdbc, "First event with A1");
        long secondEvent = insertEvent(jdbc, "Second event with A1");
        insertSeat(jdbc, firstEvent, "A1");
        insertSeat(jdbc, secondEvent, "A1");
        assertEquals(2L, jdbc.queryForObject(
                "SELECT count(*) FROM seats WHERE event_id IN (?, ?) AND label = ?", Long.class, firstEvent, secondEvent, "A1"));
    }

    @Test
    void distinguishesLabelCaseWithinAnEvent() {
        long eventId = insertEvent(jdbc, "Event with case-sensitive labels");
        insertSeat(jdbc, eventId, "A1");
        insertSeat(jdbc, eventId, "a1");
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM seats WHERE event_id = ?", Long.class, eventId));
    }

    @Test
    void cannotDeleteEventWithSeats() {
        long eventId = insertEvent(jdbc, "Event protected from deletion");
        long seatId = insertSeat(jdbc, eventId, "A1");
        // Запросы выполняются в autocommit: отказ DELETE не прерывает транзакцию следующих SELECT.
        assertSqlState("23503", () -> jdbc.update("DELETE FROM events WHERE id = ?", eventId));
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM events WHERE id = ?", Long.class, eventId));
        assertEquals(eventId, jdbc.queryForObject("SELECT event_id FROM seats WHERE id = ?", Long.class, seatId));
    }

    private static PGSimpleDataSource dataSourceFor(String schema) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setURL(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        dataSource.setCurrentSchema(schema);
        return dataSource;
    }

    private static FluentConfiguration flywayFor(PGSimpleDataSource dataSource, String schema) {
        return Flyway.configure()
                .dataSource(dataSource)
                .defaultSchema(schema)
                .locations("classpath:db/migration");
    }

    private static boolean tableExists(JdbcTemplate database, String qualifiedName) {
        return Boolean.TRUE.equals(database.queryForObject(
                "SELECT to_regclass(?) IS NOT NULL", Boolean.class, qualifiedName));
    }

    private static long insertEvent(JdbcTemplate database, String name) {
        Long eventId = database.queryForObject(
                "INSERT INTO events (name, starts_at) VALUES (?, TIMESTAMPTZ '2026-12-12 18:00:00+00') RETURNING id",
                Long.class, name);
        assertNotNull(eventId);
        return eventId;
    }

    private static Long insertSeat(JdbcTemplate database, Long eventId, String label) {
        return database.queryForObject(
                "INSERT INTO seats (event_id, label) VALUES (?, ?) RETURNING id",
                Long.class, eventId, label);
    }

    private static void assertSqlState(String expected, Executable statement) {
        var error = assertThrows(DataIntegrityViolationException.class, statement);
        // Проверяем, какое именно ограничение сработало, по SQLSTATE, который вернул PostgreSQL.
        SQLException cause = assertInstanceOf(SQLException.class, error.getMostSpecificCause());
        assertEquals(expected, cause.getSQLState());
    }
}
