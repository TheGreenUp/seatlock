CREATE TABLE seats (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id BIGINT NOT NULL REFERENCES events(id) ON DELETE RESTRICT,
    label TEXT NOT NULL,
    CONSTRAINT chk_seats_label_not_blank CHECK (label ~ '[^[:space:]]'),
    CONSTRAINT uq_seats_event_label UNIQUE (event_id, label)
);
