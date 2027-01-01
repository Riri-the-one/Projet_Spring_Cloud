CREATE TABLE payment_outbox (
                                event_id UUID PRIMARY KEY,
                                booking_id BIGINT NOT NULL,
                                event_type VARCHAR(100) NOT NULL,
                                payload TEXT NOT NULL,
                                created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                                published_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_payment_outbox_pending
    ON payment_outbox (created_at)
    WHERE published_at IS NULL;