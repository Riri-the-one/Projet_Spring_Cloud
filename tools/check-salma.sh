#!/usr/bin/env bash
# Lecture seule, sans afficher les secrets ni le contenu des billets.
set -eu
project=${COMPOSE_PROJECT_NAME:-ticketflow-arij}
pg="${project}-postgres-1"
for service in booking-service payment-service ticket-service kafka postgres; do
  docker inspect --format '{{.Name}} {{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{end}}' "$project-$service-1"
done
sql() {
  docker exec "$pg" psql -X -U ticketflow_admin -d "ticketflow_$1" -v ON_ERROR_STOP=1 -c "$2"
}
sql booking 'SELECT id, status, expires_at FROM bookings ORDER BY id DESC LIMIT 5'
sql payment 'SELECT booking_id, status FROM payments ORDER BY booking_id DESC LIMIT 5'
sql payment 'SELECT booking_id, event_type, published_at FROM payment_outbox ORDER BY created_at DESC LIMIT 5'
sql ticket 'SELECT booking_id, status FROM tickets ORDER BY booking_id DESC LIMIT 5'
kafka="$project-kafka-1"
if docker exec "$kafka" sh -c 'test -x /opt/kafka/bin/kafka-consumer-groups.sh'; then
  docker exec "$kafka" /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --command-config /opt/ticketflow-kafka/client.properties --describe --group ticketflow-booking-v1
else
  docker exec "$kafka" /java/bin/java -cp '/libs/*' org.apache.kafka.tools.consumer.group.ConsumerGroupCommand --bootstrap-server kafka:9092 --describe --group ticketflow-booking-v1
fi
