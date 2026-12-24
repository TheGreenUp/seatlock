ALTER TABLE seats
    ADD COLUMN hold_id UUID,
    ADD COLUMN hold_expires_at TIMESTAMP WITH TIME ZONE,
    ADD CONSTRAINT uq_seats_hold_id UNIQUE (hold_id),
    ADD CONSTRAINT chk_seats_hold_consistent CHECK (
        (hold_id IS NULL AND hold_expires_at IS NULL)
        OR (hold_id IS NOT NULL AND hold_expires_at IS NOT NULL AND isfinite(hold_expires_at))
    );
