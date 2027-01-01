-- No row means the default: every notification is enabled.
CREATE TABLE notification_preferences (
    customer_id bigint PRIMARY KEY CHECK (customer_id>0),
    cancellations boolean NOT NULL,
    live boolean NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL
);
-- SKIPPED: received and kept for deduplication, but the customer had turned this kind off.
ALTER TABLE notifications DROP CONSTRAINT notifications_status_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_status_check
    CHECK (status IN ('PENDING','RETRY','SENT','DEAD','SKIPPED'));
