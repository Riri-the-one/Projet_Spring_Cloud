package com.ticketflow.notificationservice.kafka;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reader for the provisional business envelope, with no scalar coercion. */
record BusinessEnvelope(UUID id, String type, String source, long version, Instant time, long bookingId, JsonNode data) {
    private static final Instant MAX_TIME = Instant.parse("9999-12-31T23:59:59Z");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    static BusinessEnvelope read(String key, String raw) {
        if (raw == null || raw.length() > 65536) throw invalid();
        try {
            var root = JSON.readTree(raw);
            var data = root.path("data");
            var token = string(root, "eventId", 36);
            var id = UUID.fromString(token);
            long bookingId = positive(data, "bookingId");
            String aggregate = Long.toString(bookingId);
            if (!root.isObject() || !data.isObject() || !id.toString().equalsIgnoreCase(token)
                    || positive(root, "schemaVersion") != 1
                    || !aggregate.equals(key) || !aggregate.equals(string(root, "aggregateId", 19))) {
                throw invalid();
            }
            string(root, "correlationId", 128);
            return new BusinessEnvelope(id, string(root, "eventType", 100), string(root, "source", 40),
                    positive(root, "aggregateVersion"), instant(root, "occurredAt"), bookingId, data);
        } catch (RuntimeException malformed) {
            throw invalid();
        }
    }

    static String string(JsonNode parent, String name, int limit) {
        var node = parent.path(name);
        if (!node.isTextual()) throw invalid();
        var value = node.asString();
        if (value.isBlank() || value.length() > limit) throw invalid();
        return value;
    }

    static long positive(JsonNode parent, String name) {
        var node = parent.path(name);
        if (!node.isIntegralNumber() || !node.canConvertToLong() || node.asLong() < 1) throw invalid();
        return node.asLong();
    }

    static Instant instant(JsonNode parent, String name) {
        var value = string(parent, name, 40);
        if (!value.endsWith("Z")) throw invalid();
        try {
            var instant = Instant.parse(value);
            if (instant.isBefore(Instant.EPOCH) || instant.isAfter(MAX_TIME)) throw invalid();
            return instant;
        } catch (java.time.DateTimeException malformed) {
            throw invalid();
        }
    }

    static IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_BUSINESS_EVENT");
    }
}
