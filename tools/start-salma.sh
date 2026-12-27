#!/usr/bin/env bash
# Mise à jour des deux services sur la pile locale déjà installée.
set -eu
cd "$(dirname "$0")/.."
project=${COMPOSE_PROJECT_NAME:-ticketflow-arij}
# Ticket already publishes port 8086 on the local stack.
export TICKETFLOW_PAYMENT_PORT=${TICKETFLOW_PAYMENT_PORT:-18086}
existing() {
  docker inspect --format '{{json .Config.Env}}' "$project-$1-1" |
    node -e '
      const name = process.argv[1] + "=";
      const entry = JSON.parse(require("fs").readFileSync(0,"utf8")).find(v => v.startsWith(name));
      if (!entry || entry === name) {
        console.error("Variable manquante : " + process.argv[1]);
        process.exit(1);
      }
      process.stdout.write(entry.slice(name.length));
    ' "$2"
}
compose=(docker compose -p "$project" -f infra/docker-compose.yml
  -f infra/docker-compose.postgresql.yml -f infra/docker-compose.kafka.yml
  -f infra/docker-compose.booking-payment.yml -f infra/docker-compose.salma-local.yml
  --profile postgresql --profile kafka)
if [ "${1:-}" != --check ]; then
  bash mvnw -B -ntp -pl services/booking-service,services/payment-service -am package
fi
BOOKING_DB_PASSWORD=${BOOKING_DB_PASSWORD:-$(existing booking-service SPRING_DATASOURCE_PASSWORD)}
PAYMENT_DB_PASSWORD=${PAYMENT_DB_PASSWORD:-$(existing payment-service PAYMENT_DB_PASSWORD)}
BOOKING_CLIENT_SECRET=${BOOKING_CLIENT_SECRET:-$(existing booking-service BOOKING_CLIENT_SECRET)}
export BOOKING_DB_PASSWORD PAYMENT_DB_PASSWORD BOOKING_CLIENT_SECRET
"${compose[@]}" config --quiet
if [ "${1:-}" = --check ]; then exit 0; fi
for service in booking-service payment-service; do
  test -s "services/$service/target/$service-0.0.1-SNAPSHOT.jar"
done
"${compose[@]}" up -d --no-build --pull never --no-deps --force-recreate --wait --wait-timeout 240 booking-service payment-service
