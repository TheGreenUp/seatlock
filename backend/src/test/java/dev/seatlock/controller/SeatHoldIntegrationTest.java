package dev.seatlock.controller;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
// Deliberately NOT @Transactional: fixtures are committed, each request owns its transaction.
class SeatHoldIntegrationTest {
    @Container
    @ServiceConnection
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private long eventId;
    private long otherEventId;
    private long seatId;
    private long otherSeatId;

    @BeforeEach
    void fixtures() {
        eventId = event("Hold test event");
        otherEventId = event("Other hold event");
        seatId = seat(eventId, "A1");
        otherSeatId = seat(eventId, "A2");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM seats WHERE event_id IN (?, ?)", eventId, otherEventId);
        jdbc.update("DELETE FROM events WHERE id IN (?, ?)", eventId, otherEventId);
    }

    @Test
    void createsOpaqueHoldWithFiveMinuteUtcExpirationAndUpdatesOnlyOneSeat() throws Exception {
        Instant before = dbNow();
        MvcResult result = request(seatId).andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2))).andReturn();
        Instant after = dbNow();
        UUID id = UUID.fromString(field(result, "holdId"));
        String expiration = field(result, "expiresAt");
        assertTrue(expiration.endsWith("Z"));
        Instant expires = Instant.parse(expiration);
        assertFalse(expires.isBefore(before.plus(Duration.ofMinutes(5))));
        assertFalse(expires.isAfter(after.plus(Duration.ofMinutes(5))));
        assertEquals(id, storedId(seatId));
        assertEquals(expires, jdbc.queryForObject("SELECT hold_expires_at FROM seats WHERE id = ?",
                (row, index) -> row.getTimestamp(1).toInstant(), seatId));
        assertNull(storedId(otherSeatId));
        inventory("HELD");
    }

    @Test
    void conflictDoesNotReplaceOrExtendExistingHold() throws Exception {
        MvcResult first = request(seatId).andExpect(status().isCreated()).andReturn();
        Instant expiration = jdbc.queryForObject("SELECT hold_expires_at FROM seats WHERE id = ?",
                (row, index) -> row.getTimestamp(1).toInstant(), seatId);
        request(seatId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_HELD"));
        assertEquals(UUID.fromString(field(first, "holdId")), storedId(seatId));
        assertEquals(expiration, jdbc.queryForObject("SELECT hold_expires_at FROM seats WHERE id = ?",
                (row, index) -> row.getTimestamp(1).toInstant(), seatId));
    }

    @Test
    void expiredHoldIsAvailableAndCanBeReplacedWithoutWaitingForTtl() throws Exception {
        MvcResult first = request(seatId).andExpect(status().isCreated()).andReturn();
        expireSeat();
        inventory("AVAILABLE");
        MvcResult second = request(seatId).andExpect(status().isCreated()).andReturn();
        assertNotEquals(field(first, "holdId"), field(second, "holdId"));
        assertEquals(UUID.fromString(field(second, "holdId")), storedId(seatId));
        inventory("HELD");
    }

    @Test
    void ignoresClientSuppliedTimeAndTtl() throws Exception {
        Instant before = dbNow();
        MvcResult result = mvc.perform(post(url(eventId, seatId) + "?ttl=1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiresAt\":\"2099-01-01T00:00:00Z\",\"ttl\":1}"))
                .andExpect(status().isCreated()).andReturn();
        Instant after = dbNow();
        Instant expires = Instant.parse(field(result, "expiresAt"));
        assertFalse(expires.isBefore(before.plusSeconds(300)));
        assertFalse(expires.isAfter(after.plusSeconds(300)));
    }

    @Test
    void unknownAndCrossEventSeatsReturn404WithoutMutation() throws Exception {
        long missing = Long.MAX_VALUE;
        mvc.perform(post(url(missing, seatId))).andExpect(status().isNotFound());
        mvc.perform(post(url(eventId, missing))).andExpect(status().isNotFound());
        mvc.perform(post(url(otherEventId, seatId))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_FOUND"));
        assertNull(storedId(seatId));
        assertNull(storedId(otherSeatId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "9223372036854775808"})
    void invalidIdsReturn400WithoutMutation(String invalid) throws Exception {
        mvc.perform(post("/api/v1/events/{event}/seats/{seat}/holds", invalid, seatId))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT_ID"));
        mvc.perform(post("/api/v1/events/{event}/seats/{seat}/holds", eventId, invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SEAT_ID"));
        assertNull(storedId(seatId));
    }

    @Test
    void concurrentRequestsHaveExactlyOneWinnerForAnAvailableSeat() throws Exception {
        race();
    }

    @Test
    void concurrentRequestsHaveExactlyOneWinnerForAnExpiredHold() throws Exception {
        UUID previous = UUID.randomUUID();
        jdbc.update("UPDATE seats SET hold_id = ?, hold_expires_at = clock_timestamp() - INTERVAL '1 second' WHERE id = ?",
                previous, seatId);
        race();
        assertNotEquals(previous, storedId(seatId));
    }

    @Test
    void independentSeatsCanBothBeHeld() throws Exception {
        request(seatId).andExpect(status().isCreated());
        request(otherSeatId).andExpect(status().isCreated());
        assertNotNull(storedId(seatId));
        assertNotNull(storedId(otherSeatId));
        assertNotEquals(storedId(seatId), storedId(otherSeatId));
    }

    @Test
    void waitingRequestUsesTimeAfterLockAcquisitionAndDoesNotBlockAnotherSeat() throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            Instant expiry;
            try (var update = blocker.prepareStatement("""
                    UPDATE seats SET hold_id = ?, hold_expires_at = clock_timestamp() + INTERVAL '300 milliseconds'
                    WHERE id = ? RETURNING hold_expires_at
                    """)) {
                update.setObject(1, UUID.randomUUID());
                update.setLong(2, seatId);
                try (var rows = update.executeQuery()) {
                    assertTrue(rows.next());
                    expiry = rows.getTimestamp(1).toInstant();
                }
            }
            Future<MvcResult> waiting = executor.submit(() -> request(seatId).andReturn());
            // Observe an actual PostgreSQL lock wait, not merely a submitted Java task.
            await(() -> Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                                   WHERE datname = current_database() AND wait_event_type = 'Lock'
                                   AND query LIKE '%FOR UPDATE%')
                    """, Boolean.class)));
            request(otherSeatId).andExpect(status().isCreated());
            await(() -> !dbNow().isBefore(expiry));
            Instant releasedAt = dbNow();
            blocker.commit();
            MvcResult result = waiting.get(10, TimeUnit.SECONDS);
            assertEquals(201, result.getResponse().getStatus());
            assertFalse(Instant.parse(field(result, "expiresAt")).isBefore(releasedAt.plusSeconds(300)));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private void race() throws Exception {
        int contenders = 4;
        var start = new CyclicBarrier(contenders);
        var executor = Executors.newFixedThreadPool(contenders);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < contenders; i++) {
                futures.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return request(seatId).andReturn();
                }));
            }
            int successes = 0;
            int conflicts = 0;
            UUID winner = null;
            for (var future : futures) {
                MvcResult result = future.get(15, TimeUnit.SECONDS);
                int status = result.getResponse().getStatus();
                if (status == 201) {
                    successes++;
                    winner = UUID.fromString(field(result, "holdId"));
                } else {
                    assertEquals(409, status, result.getResponse().getContentAsString());
                    conflicts++;
                }
            }
            assertEquals(1, successes);
            assertEquals(contenders - 1, conflicts);
            assertEquals(winner, storedId(seatId));
            assertNull(storedId(otherSeatId));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void releasesActiveHoldClearsBothFieldsAndAllowsANewAcquisition() throws Exception {
        UUID first = acquire(seatId);
        UUID other = acquire(otherSeatId);
        Instant otherExpiration = storedExpiration(otherSeatId);

        release(first).andExpect(status().isNoContent()).andExpect(content().string(""));
        assertNull(storedId(seatId));
        assertNull(storedExpiration(seatId));
        mvc.perform(get("/api/v1/events/{event}/seats", eventId))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].holdId").doesNotExist())
                .andExpect(jsonPath("$[1].status").value("HELD"));
        assertEquals(other, storedId(otherSeatId));
        assertEquals(otherExpiration, storedExpiration(otherSeatId));

        release(first).andExpect(status().isNoContent());
        assertNotEquals(first, acquire(seatId));
    }

    @Test
    void releasesMatchingExpiredHoldAndAlreadyAvailableSeat() throws Exception {
        release(UUID.randomUUID()).andExpect(status().isNoContent());
        assertNull(storedId(seatId));
        assertNull(storedExpiration(seatId));

        UUID held = acquire(seatId);
        expireSeat();
        release(held).andExpect(status().isNoContent());
        assertNull(storedId(seatId));
        assertNull(storedExpiration(seatId));
        release(held).andExpect(status().isNoContent());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void mismatchedIdentifierPreservesActiveAndExpiredHolds(boolean expired) throws Exception {
        UUID held = acquire(seatId);
        if (expired) {
            expireSeat();
        }
        Instant expiration = storedExpiration(seatId);
        release(UUID.randomUUID()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLD_MISMATCH"));
        assertEquals(held, storedId(seatId));
        assertEquals(expiration, storedExpiration(seatId));
    }

    @Test
    void delayedReleaseCannotClearOrShortenANewerHold() throws Exception {
        UUID first = acquire(seatId);
        expireSeat();
        UUID second = acquire(seatId);
        Instant secondExpiration = storedExpiration(seatId);

        release(first).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLD_MISMATCH"));
        assertEquals(second, storedId(seatId));
        assertEquals(secondExpiration, storedExpiration(seatId));
        inventory("HELD");
    }

    @Test
    void releaseOfUnknownOrCrossEventResourcesDoesNotMutateHeldSeats() throws Exception {
        UUID held = acquire(seatId);
        Instant expiration = storedExpiration(seatId);
        mvc.perform(delete(url(Long.MAX_VALUE, seatId) + "/" + held)).andExpect(status().isNotFound());
        mvc.perform(delete(url(eventId, Long.MAX_VALUE) + "/" + held)).andExpect(status().isNotFound());
        mvc.perform(delete(url(otherEventId, seatId) + "/" + held)).andExpect(status().isNotFound());
        assertEquals(held, storedId(seatId));
        assertEquals(expiration, storedExpiration(seatId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "9223372036854775808"})
    void releaseRejectsInvalidNumericIdsWithoutMutation(String invalid) throws Exception {
        UUID held = acquire(seatId);
        Instant expiration = storedExpiration(seatId);
        mvc.perform(delete("/api/v1/events/{event}/seats/{seat}/holds/{hold}", invalid, seatId, held))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT_ID"));
        mvc.perform(delete("/api/v1/events/{event}/seats/{seat}/holds/{hold}", eventId, invalid, held))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SEAT_ID"));
        assertEquals(held, storedId(seatId));
        assertEquals(expiration, storedExpiration(seatId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "1-1-1-1-1", "e6a51a71-272f-4019-af18-7f7761390aag"})
    void releaseRejectsMalformedUuidWithoutMutation(String invalid) throws Exception {
        UUID held = acquire(seatId);
        Instant expiration = storedExpiration(seatId);
        mvc.perform(delete(url(eventId, seatId) + "/" + invalid)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_ID"));
        assertEquals(held, storedId(seatId));
        assertEquals(expiration, storedExpiration(seatId));
    }

    @RepeatedTest(8)
    void concurrentExpiredReleaseAndReacquisitionPreserveTheNewWinner() throws Exception {
        UUID first = acquire(seatId);
        expireSeat();
        var start = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> releasing = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return release(first).andReturn();
            });
            Future<MvcResult> acquiring = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return request(seatId).andReturn();
            });
            MvcResult acquired = acquiring.get(15, TimeUnit.SECONDS);
            MvcResult released = releasing.get(15, TimeUnit.SECONDS);
            assertEquals(201, acquired.getResponse().getStatus());
            int releaseStatus = released.getResponse().getStatus();
            assertTrue(releaseStatus == 204 || releaseStatus == 409,
                    "Unexpected release status: " + releaseStatus);
            UUID second = UUID.fromString(field(acquired, "holdId"));
            assertNotEquals(first, second);
            assertEquals(second, storedId(seatId));
            assertEquals(Instant.parse(field(acquired, "expiresAt")), storedExpiration(seatId));
            if (releaseStatus == 409) {
                assertEquals("HOLD_MISMATCH", field(released, "code"));
            } else {
                assertEquals("", released.getResponse().getContentAsString());
            }
            assertNull(storedId(otherSeatId));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private UUID acquire(long seat) throws Exception {
        return UUID.fromString(field(request(seat).andExpect(status().isCreated()).andReturn(), "holdId"));
    }

    private org.springframework.test.web.servlet.ResultActions release(UUID holdId) throws Exception {
        return mvc.perform(delete(url(eventId, seatId) + "/" + holdId));
    }

    private Instant storedExpiration(long seat) {
        return jdbc.queryForObject("SELECT hold_expires_at FROM seats WHERE id = ?",
                (row, index) -> {
                    var timestamp = row.getTimestamp(1);
                    return timestamp == null ? null : timestamp.toInstant();
                }, seat);
    }

    private void inventory(String expectedStatus) throws Exception {
        mvc.perform(get("/api/v1/events/{event}/seats", eventId)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(seatId))
                .andExpect(jsonPath("$[0].status").value(expectedStatus))
                .andExpect(jsonPath("$[0].holdId").doesNotExist())
                .andExpect(jsonPath("$[0].holdExpiresAt").doesNotExist())
                .andExpect(jsonPath("$[0]", aMapWithSize(3)))
                .andExpect(jsonPath("$[1].status").value("AVAILABLE"));
    }

    private org.springframework.test.web.servlet.ResultActions request(long id) throws Exception {
        return mvc.perform(post(url(eventId, id)));
    }

    private static String url(long event, long seat) {
        return "/api/v1/events/" + event + "/seats/" + seat + "/holds";
    }

    private static String field(MvcResult result, String name) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$." + name);
    }

    private UUID storedId(long id) {
        return jdbc.queryForObject("SELECT hold_id FROM seats WHERE id = ?",
                (row, index) -> row.getObject(1, UUID.class), id);
    }

    private Instant dbNow() {
        return jdbc.queryForObject("SELECT clock_timestamp()", (row, index) -> row.getTimestamp(1).toInstant());
    }

    private void expireSeat() {
        jdbc.update("UPDATE seats SET hold_expires_at = clock_timestamp() WHERE id = ?", seatId);
    }

    private long event(String name) {
        return jdbc.queryForObject("INSERT INTO events(name, starts_at) VALUES (?, clock_timestamp()) RETURNING id",
                Long.class, name);
    }

    private long seat(long event, String label) {
        return jdbc.queryForObject("INSERT INTO seats(event_id, label) VALUES (?, ?) RETURNING id", Long.class, event, label);
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                fail("Timed out waiting for PostgreSQL condition");
            }
            Thread.sleep(10);
        }
    }
}
