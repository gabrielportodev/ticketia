ALTER TABLE tickets
    ADD COLUMN closed_by VARCHAR(255),
    ADD COLUMN closed_at TIMESTAMPTZ;

UPDATE tickets SET status = 'CLOSED', closed_by = reply.sent_by, closed_at = reply.sent_at
FROM ticket_replies reply WHERE reply.protocol = tickets.protocol;
