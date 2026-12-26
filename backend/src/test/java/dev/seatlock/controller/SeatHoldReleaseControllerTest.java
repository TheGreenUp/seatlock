package dev.seatlock.controller;

import dev.seatlock.exceptions.GlobalControllerAdvice;
import dev.seatlock.exceptions.InvalidHoldIdException;
import dev.seatlock.repository.SeatHoldRepository;
import dev.seatlock.service.SeatHoldService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SeatHoldReleaseControllerTest {
    private static final UUID HOLD = UUID.fromString("e6a51a71-272f-4019-af18-7f7761390aaf");
    private StubRepository repository;
    private SeatHoldService service;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        repository = new StubRepository();
        service = new SeatHoldService(repository);
        mvc = MockMvcBuilders.standaloneSetup(new SeatHoldController(service))
                .setControllerAdvice(new GlobalControllerAdvice()).build();
    }

    @Test
    void matchingHoldReturns204WithoutBodyAndCanBeReleasedAgain() throws Exception {
        mvc.perform(delete(url(HOLD))).andExpect(status().isNoContent()).andExpect(content().string(""));
        mvc.perform(delete(url(HOLD))).andExpect(status().isNoContent()).andExpect(content().string(""));
        assertNull(repository.storedHold);
        assertEquals(1, repository.clearCalls);
    }

    @Test
    void alreadyAvailableSeatReturns204WithoutUpdate() throws Exception {
        repository.storedHold = null;
        mvc.perform(delete(url(UUID.randomUUID()))).andExpect(status().isNoContent());
        assertTrue(repository.locked);
        assertEquals(0, repository.clearCalls);
    }

    @Test
    void anotherHoldReturns409WithoutChangingItOrLeakingIdentifiers() throws Exception {
        mvc.perform(delete(url(UUID.randomUUID()))).andExpect(status().isConflict())
                .andExpect(content().json("""
                        {"status":409,"code":"HOLD_MISMATCH","message":"Seat has a different hold"}
                        """));
        assertEquals(HOLD, repository.storedHold);
        assertEquals(0, repository.clearCalls);
    }

    @Test
    void missingOrCrossEventSeatReturns404WithoutUpdate() throws Exception {
        repository.exists = false;
        mvc.perform(delete(url(HOLD))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_FOUND"));
        assertEquals(0, repository.clearCalls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "9223372036854775808"})
    void invalidNumericIdsReturn400BeforeDatabaseAccess(String invalid) throws Exception {
        mvc.perform(delete("/api/v1/events/{event}/seats/2/holds/{hold}", invalid, HOLD))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EVENT_ID"));
        mvc.perform(delete("/api/v1/events/1/seats/{seat}/holds/{hold}", invalid, HOLD))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SEAT_ID"));
        assertFalse(repository.locked);
        assertEquals(0, repository.clearCalls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-uuid", "1-1-1-1-1", "e6a51a71272f4019af187f7761390aaf", "e6a51a71-272f-4019-af18-7f7761390aag"})
    void malformedUuidReturns400BeforeDatabaseAccess(String invalid) throws Exception {
        mvc.perform(delete("/api/v1/events/1/seats/2/holds/{hold}", invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_HOLD_ID"));
        assertFalse(repository.locked);
        assertEquals(0, repository.clearCalls);
    }

    @Test
    void uppercaseUuidIdentifiesTheSameHold() throws Exception {
        mvc.perform(delete("/api/v1/events/1/seats/2/holds/{hold}", HOLD.toString().toUpperCase(Locale.ROOT)))
                .andExpect(status().isNoContent());
        assertNull(repository.storedHold);
    }

    @Test
    void failedConditionalUpdateIsNotReportedAsSuccessfulRelease() throws Exception {
        repository.updateSucceeds = false;
        mvc.perform(delete(url(HOLD))).andExpect(status().isConflict());
        assertEquals(HOLD, repository.storedHold);
    }

    @Test
    void nullHoldIdIsRejectedForDirectServiceCall() {
        assertThrows(InvalidHoldIdException.class, () -> service.release(1L, 2L, null));
        assertFalse(repository.locked);
    }

    private static String url(UUID id) {
        return "/api/v1/events/1/seats/2/holds/" + id;
    }

    private static class StubRepository extends SeatHoldRepository {
        private UUID storedHold = HOLD;
        private boolean exists = true;
        private boolean locked;
        private boolean updateSucceeds = true;
        private int clearCalls;

        StubRepository() {
            super(null);
        }

        @Override
        public Optional<LockedSeat> findSeatHoldForUpdate(long eventId, long seatId) {
            assertEquals(1L, eventId);
            assertEquals(2L, seatId);
            locked = true;
            return exists ? Optional.of(new LockedSeat(storedHold)) : Optional.empty();
        }

        @Override
        public int clearMatchingHold(long eventId, long seatId, UUID id) {
            assertTrue(locked);
            assertEquals(1L, eventId);
            assertEquals(2L, seatId);
            assertEquals(storedHold, id);
            clearCalls++;
            if (!updateSucceeds) {
                return 0;
            }
            storedHold = null;
            return 1;
        }
    }
}
