ALTER TABLE outbox_event
    ADD COLUMN lease_token CHAR(36) DEFAULT NULL AFTER lease_until;

CREATE INDEX idx_outbox_lease ON outbox_event (status, lease_until);
