# Fonctions communes aux verifications TP6 et TP7 (executees DANS le conteneur kafka).
set -u
cd /opt/kafka/bin
# Petites JVM a demarrage rapide pour les outils en ligne de commande (le broker n'est pas concerne).
export KAFKA_HEAP_OPTS=-Xmx192m KAFKA_JVM_PERFORMANCE_OPTS='-XX:+UseSerialGC -XX:TieredStopAtLevel=1'
OUT=$(mktemp -d /tmp/tp.XXXXXX)
FAILS=0; CHECKS=0; PIDS=""

title() { printf '\n===== %s =====\n' "$1"; }
check() { # check "libelle" condition...
  local label=$1; shift; CHECKS=$((CHECKS+1))
  if "$@"; then echo "[OK]    $label"; else echo "[ECHEC] $label"; FAILS=$((FAILS+1)); fi
}
until_ok() { # until_ok secondes commande...
  local end=$((SECONDS+$1)); shift
  until "$@"; do [ $SECONDS -ge $end ] && return 1; sleep 1; done
}
stop() { for p in "$@"; do kill -TERM "$p" 2>/dev/null; done; for p in "$@"; do wait "$p" 2>/dev/null; done; return 0; }
lines_at_least() { [ "$(grep -c "$2" "$1" 2>/dev/null)" -ge "$3" ]; }
cleanup() { for p in $(jobs -p); do kill -TERM "$p" 2>/dev/null; done; rm -rf "$OUT"; }
trap cleanup EXIT
finish() { printf '\nBILAN %s : %d verifications, %d echec(s)\n' "$1" "$CHECKS" "$FAILS"; [ "$FAILS" -eq 0 ]; }
