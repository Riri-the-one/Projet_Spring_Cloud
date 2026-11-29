
CREATE TABLE ticket_kafka_rejections (
    topic varchar(200) NOT NULL,
    partition_id integer NOT NULL,
    record_offset bigint NOT NULL,
    payload_hash varchar(64) NOT NULL,
    reason varchar(40) NOT NULL,
    cancelled_booking_id bigint,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (topic, partition_id, record_offset)
);

CREATE INDEX ix_ticket_kafka_rejections_cancelled_booking
    ON ticket_kafka_rejections (cancelled_booking_id)
    WHERE cancelled_booking_id IS NOT NULL;
