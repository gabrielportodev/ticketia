ALTER TABLE ticket_outbox
    ADD COLUMN delivery_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN failure_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN failed_at TIMESTAMPTZ;

DROP INDEX ticket_outbox_pending_idx;

CREATE INDEX ticket_outbox_pending_idx ON ticket_outbox (available_at, occurred_at, event_id)
    WHERE published_at IS NULL;
