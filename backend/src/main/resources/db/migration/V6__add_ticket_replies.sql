ALTER TABLE tickets ADD COLUMN access_key_hash VARCHAR(64);

CREATE TABLE ticket_replies (
    protocol UUID PRIMARY KEY REFERENCES tickets (protocol),
    message VARCHAR(4000) NOT NULL,
    sent_by VARCHAR(255) NOT NULL,
    sent_at TIMESTAMPTZ NOT NULL
);
