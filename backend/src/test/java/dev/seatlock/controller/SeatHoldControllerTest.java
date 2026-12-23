package dev.seatlock.controller;

import dev.seatlock.dto.SeatHoldDto;
import dev.seatlock.exceptions.GlobalControllerAdvice;
import dev.seatlock.repository.SeatHoldRepository;
import dev.seatlock.service.SeatHoldService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// HTTP/error contract without Docker or runtime instrumentation. Atomicity is covered by PostgreSQL tests.
class SeatHoldControllerTest {
    private StubRepository repository;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        repository = new StubRepository();
        mvc = MockMvcBuilders.standaloneSetup(new SeatHoldController(new SeatHoldService(repository)))
                .setControllerAdvice(new GlobalControllerAdvice()).build();
    }

    @Test
    void returns201WithServerGeneratedIdentifierAndExpiration() throws Exception {
        mvc.perform(post("/api/v1/events/1/seats/2/holds")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.holdId").value(StubRepository.HOLD.holdId().toString()))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-23T12:05:00Z"));
        assertNotNull(repository.generatedId);
    }

    @Test
    void missingOrCrossEventSeatReturns404BeforeAnyUpdate() throws Exception {
        repository.exists = false;
        mvc.perform(post("/api/v1/events/1/seats/2/holds")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_FOUND"));
        assertFalse(repository.updateAttempted);
    }

    @Test
    void activeHoldReturns409() throws Exception {
        repository.available = false;
        mvc.perform(post("/api/v1/events/1/seats/2/holds")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_HELD"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "9223372036854775808"})
    void invalidIdsReturnConsistent400AndDoNotAccessDatabase(String invalid) throws Exception {
        mvc.perform(post("/api/v1/events/{event}/seats/2/holds", invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT_ID"));
        mvc.perform(post("/api/v1/events/1/seats/{seat}/holds", invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SEAT_ID"));
        assertFalse(repository.lockAttempted);
        assertFalse(repository.updateAttempted);
    }

    private static class StubRepository extends SeatHoldRepository {
        private static final SeatHoldDto HOLD = new SeatHoldDto(
                UUID.fromString("e6a51a71-272f-4019-af18-7f7761390aaf"), Instant.parse("2026-12-23T12:05:00Z"));
        private boolean exists = true;
        private boolean available = true;
        private boolean lockAttempted;
        private boolean updateAttempted;
        private UUID generatedId;

        StubRepository() {
            super(null);
        }

        @Override
        public boolean lockSeat(long eventId, long seatId) {
            lockAttempted = true;
            return exists;
        }

        @Override
        public Optional<SeatHoldDto> acquireIfAvailable(long eventId, long seatId, UUID id) {
            assertTrue(lockAttempted);
            updateAttempted = true;
            generatedId = id;
            return available ? Optional.of(HOLD) : Optional.empty();
        }
    }
}
