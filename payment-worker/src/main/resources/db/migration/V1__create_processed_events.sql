CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    payment_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_processed_events_payment_id
    ON processed_events (payment_id);
