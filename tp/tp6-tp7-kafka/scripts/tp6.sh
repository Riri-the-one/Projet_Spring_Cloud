#!/bin/bash
# TP6 - exercices 1 a 5 et 7. L'exercice 6 (reseau) est lance depuis Windows par Test-Tp6.ps1.
. /tp/lib.sh
BS=kafka:9092
T=ticketflow.payment.succeeded
G=notification-service

topics()   { ./kafka-topics.sh --bootstrap-server $BS "$@"; }
groups()   { ./kafka-consumer-groups.sh --bootstrap-server $BS "$@" 2>&1; }
produce()  { ./kafka-console-producer.sh --bootstrap-server $BS --topic "${1:-$T}" --property parse.key=true --property key.separator=: ; }
consume()  { exec ./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --property print.partition=true --property print.key=true "$@"; }
total()    { ./kafka-get-offsets.sh --bootstrap-server $BS --topic $T "$@" | awk -F: '{s+=$3} END{print s+0}'; }
describe() { groups --describe --group $G > "$OUT/desc"; }
members()  { describe; awk -v g=$G '$1==g && $7!="-"{print $7}' "$OUT/desc" | sort -u | wc -l; }
# Un "-" signifie "aucun offset valide" : tout le contenu de la partition reste alors a lire.
lag()      { describe; awk -v g=$G '$1==g{s+=($6=="-" ? $5 : $6)} END{print s+0}' "$OUT/desc"; }
members_are() { [ "$(members)" -eq "$1" ]; }
lag_is()   { [ "$(lag)" -eq "$1" ]; }
all_assigned() { describe; [ "$(awk -v g=$G '$1==g && $7!="-"' "$OUT/desc" | wc -l)" -eq 3 ]; }
# Chaque cle ne doit apparaitre que chez un seul consommateur.
one_reader_per_key() { for k in "$@"; do local n=0; for f in "$OUT/t1" "$OUT/t2"; do grep -q "$k" "$f" && n=$((n+1)); done; [ $n -eq 1 ] || return 1; done; }

for t in $T ticketflow.payment.failed ticketflow.booking.cancelled ticketflow.booking.status; do topics --delete --if-exists --topic $t >/dev/null 2>&1; done
for g in $G analytics; do groups --delete --group $g >/dev/null; done

title "Exercice 1 - Creer et decrire un topic"
for t in $T ticketflow.payment.failed ticketflow.booking.cancelled; do topics --create --topic $t --partitions 3 --replication-factor 1 2>/dev/null; done
topics --list | tee "$OUT/list"
check "les trois topics du TP existent" [ "$(grep -cE '^ticketflow\.(payment\.(succeeded|failed)|booking\.cancelled)$' "$OUT/list")" -eq 3 ]
topics --describe --topic $T | tee "$OUT/d"
check "3 partitions, replication 1, leader 1" [ "$(grep -c 'Leader: 1' "$OUT/d")" -eq 3 ]
topics --create --topic tp6-rf3 --partitions 3 --replication-factor 3 > "$OUT/rf3" 2>&1; RC=$?
grep -m1 -i 'replication' "$OUT/rf3"
check "replication-factor 3 refuse avec un seul broker" [ $RC -ne 0 ]

title "Exercice 2 - Produire et consommer"
./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --from-beginning > "$OUT/live" 2>/dev/null & C=$!
printf '%s\n' '{"bookingId":1,"amount":300.00}' '{"bookingId":2,"amount":150.00}' '{"bookingId":3,"amount":90.00}' | ./kafka-console-producer.sh --bootstrap-server $BS --topic $T
until_ok 20 lines_at_least "$OUT/live" bookingId 3; cat "$OUT/live"; stop $C
check "les 3 messages arrivent chez le consommateur en attente" lines_at_least "$OUT/live" bookingId 3
( ./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --from-beginning --timeout-ms 6000 > "$OUT/again" 2>/dev/null ) &
A=$!
( ./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --timeout-ms 6000 > "$OUT/latest" 2>/dev/null ) &
B=$!; wait $A $B
check "relecture avec --from-beginning : 3 messages (lire ne supprime rien)" [ "$(wc -l < "$OUT/again")" -eq 3 ]
check "relecture sans --from-beginning : aucun message" [ "$(wc -l < "$OUT/latest")" -eq 0 ]

title "Exercice 3 - Cles, partitions et offsets"
produce <<'M'
booking-10:{"event":"PaymentSucceeded","bookingId":10}
booking-11:{"event":"PaymentSucceeded","bookingId":11}
booking-10:{"event":"BookingConfirmed","bookingId":10}
booking-12:{"event":"PaymentSucceeded","bookingId":12}
booking-11:{"event":"BookingConfirmed","bookingId":11}
booking-10:{"event":"TicketIssued","bookingId":10}
booking-12:{"event":"BookingConfirmed","bookingId":12}
booking-11:{"event":"TicketIssued","bookingId":11}
M
./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --from-beginning --max-messages 11 --timeout-ms 15000 \
  --property print.partition=true --property print.offset=true --property print.key=true 2>/dev/null | tee "$OUT/keys"
same_partition() { for k in booking-10 booking-11 booking-12; do [ "$(grep "$k" "$OUT/keys" | cut -f1 | sort -u | wc -l)" -eq 1 ] || return 1; done; }
key_order() { [ "$(grep booking-10 "$OUT/keys" | grep -oE 'PaymentSucceeded|BookingConfirmed|TicketIssued' | tr '\n' ' ')" = "PaymentSucceeded BookingConfirmed TicketIssued " ]; }
check "meme cle = meme partition" same_partition
check "ordre conserve pour booking-10" key_order
./kafka-get-offsets.sh --bootstrap-server $BS --topic $T | tee "$OUT/off"
check "somme des offsets de fin = 11 (3 + 8)" [ "$(awk -F: '{s+=$3} END{print s}' "$OUT/off")" -eq 11 ]
check "offsets de debut = 0" [ "$(total --time -2)" -eq 0 ]
P=$(sort -t: -k3 -nr "$OUT/off" | head -1 | cut -d: -f2)
echo "Partition la plus remplie : $P ; lecture de 2 messages a partir de l'offset 1"
./kafka-console-consumer.sh --bootstrap-server $BS --topic $T --partition "$P" --offset 1 --max-messages 2 --property print.offset=true 2>/dev/null | tee "$OUT/two"
check "lecture ciblee : offsets 1 et 2" [ "$(cut -f1 "$OUT/two" | tr '\n' ' ')" = "Offset:1 Offset:2 " ]

title "Exercice 4 - Groupes, reequilibrage, lag, rejeu"
consume --group $G --from-beginning > "$OUT/t1" 2>/dev/null & T1=$!
consume --group $G --from-beginning > "$OUT/t2" 2>/dev/null & T2=$!
until_ok 40 members_are 2; until_ok 20 lag_is 0; cat "$OUT/desc"
check "2 membres se partagent les 3 partitions (2 + 1)" [ "$(awk -v g=$G '$1==g{print $7}' "$OUT/desc" | sort | uniq -c | awk '{print $1}' | sort | tr '\n' ' ')" = "1 2 " ]
check "lag = 0 apres lecture" lag_is 0
printf '%s\n' 'booking-20:{"event":"PaymentSucceeded"}' 'booking-21:{"event":"PaymentSucceeded"}' 'booking-22:{"event":"PaymentSucceeded"}' 'booking-20:{"event":"BookingConfirmed"}' 'booking-21:{"event":"BookingConfirmed"}' 'booking-22:{"event":"BookingConfirmed"}' | produce
six() { [ "$(cat "$OUT/t1" "$OUT/t2" | grep -c 'booking-2[012]')" -eq 6 ]; }
until_ok 15 six
echo "-- T1"; grep 'booking-2' "$OUT/t1"; echo "-- T2"; grep 'booking-2' "$OUT/t2"
check "6 messages livres une seule fois au groupe" six
check "chaque cle arrive dans un seul terminal" one_reader_per_key booking-20 booking-21 booking-22
stop $T2; until_ok 20 members_are 1
check "arret de T2 : T1 possede les 3 partitions" all_assigned
printf '%s\n' 'booking-23:{"n":1}' 'booking-24:{"n":2}' 'booking-25:{"n":3}' | produce
until_ok 15 lines_at_least "$OUT/t1" 'booking-2[345]' 3
check "tous les nouveaux messages arrivent dans T1" lines_at_least "$OUT/t1" 'booking-2[345]' 3
consume --group $G > "$OUT/t2b" 2>/dev/null & T2=$!
check "retour de T2 : le groupe se reequilibre a 2 membres" until_ok 30 members_are 2
stop $T1 $T2; until_ok 20 members_are 0
for i in 1 2 3 4 5; do echo "booking-3$i:{\"retard\":$i}"; done | produce
describe; cat "$OUT/desc"
check "groupe arrete : lag total = 5" lag_is 5
( consume --group $G --timeout-ms 9000 > "$OUT/late" 2>/dev/null ) & A=$!
( consume --group analytics --from-beginning --timeout-ms 9000 > "$OUT/ana" 2>/dev/null ) & B=$!; wait $A $B
check "reprise : exactement les 5 messages manques" [ "$(grep -c retard "$OUT/late"):$(wc -l < "$OUT/late")" = "5:5" ]
check "lag revenu a 0" lag_is 0
ALL=$(total)
check "le groupe analytics recoit tout l'historique ($ALL messages)" [ "$(wc -l < "$OUT/ana")" -eq "$ALL" ]
groups --list | tee "$OUT/gl"
check "les deux groupes sont listes" [ "$(grep -cE "^($G|analytics)$" "$OUT/gl")" -eq 2 ]
groups --group $G --topic $T --reset-offsets --to-earliest --dry-run
check "dry-run : rien ne change" lag_is 0
groups --group $G --topic $T --reset-offsets --to-earliest --execute
check "execute : lag = $ALL (tout l'historique)" lag_is "$ALL"
C4=""; for i in 1 2 3 4; do consume --group $G > "$OUT/q$i" 2>/dev/null & C4="$C4 $!"; done
# On attend la fin du reequilibrage : repartition stable 1, 1, 1, 0.
four() { groups --describe --group $G --members > "$OUT/mem"; [ "$(awk -v g=$G '$1==g{print $5}' "$OUT/mem" | sort -r | tr '\n' ' ')" = "1 1 1 0 " ]; }
until_ok 40 four; cat "$OUT/mem"
check "4 consommateurs, 3 partitions : 1 reste inactif" four
until_ok 15 lag_is 0
check "rejeu : tout l'historique relu" [ "$(cat "$OUT"/q? | wc -l)" -eq "$ALL" ]
groups --group $G --topic $T --reset-offsets --to-earliest --execute > "$OUT/refus"; cat "$OUT/refus"
check "reset refuse quand le groupe est actif" grep -qiE 'inactive|current state is' "$OUT/refus"
stop $C4

title "Exercice 5 - Retention et compaction"
conf() { ./kafka-configs.sh --bootstrap-server $BS --entity-type topics --entity-name $T "$@"; }
conf --alter --add-config retention.ms=60000; conf --describe | tee "$OUT/c1"
check "retention.ms=60000 en configuration dynamique" grep -q 'retention.ms=60000' "$OUT/c1"
conf --alter --delete-config retention.ms; conf --describe > "$OUT/c2"
check "valeur par defaut restauree" bash -c "! grep -q 'retention.ms=60000' $OUT/c2"
topics --create --topic ticketflow.booking.status --partitions 1 --replication-factor 1 --config cleanup.policy=compact 2>/dev/null
printf '%s\n' booking-30:PENDING booking-30:CONFIRMED booking-30:CANCELLED | produce ticketflow.booking.status
./kafka-console-consumer.sh --bootstrap-server $BS --topic ticketflow.booking.status --from-beginning --max-messages 3 --timeout-ms 10000 --property print.key=true 2>/dev/null | tee "$OUT/st"
check "topic compacte : dernier etat = CANCELLED" [ "$(tail -1 "$OUT/st" | cut -f2)" = CANCELLED ]

title "Exercice 7 - Scenario TicketFlow"
consume --group $G > "$OUT/t1" 2>/dev/null & T1=$!
consume --group $G > "$OUT/t2" 2>/dev/null & T2=$!
until_ok 40 members_are 2
for e in PaymentSucceeded BookingConfirmed TicketIssued; do for b in 40 41 42; do echo "booking-$b:{\"event\":\"$e\"}"; done; done | produce
nine() { [ "$(cat "$OUT/t1" "$OUT/t2" | grep -c 'booking-4')" -eq 9 ]; }; until_ok 15 nine
echo "-- T1"; cat "$OUT/t1"; echo "-- T2"; cat "$OUT/t2"
order4x() { for b in 40 41 42; do [ "$(cat "$OUT/t1" "$OUT/t2" | grep "booking-$b" | grep -oE 'PaymentSucceeded|BookingConfirmed|TicketIssued' | tr '\n' ' ')" = "PaymentSucceeded BookingConfirmed TicketIssued " ] || return 1; done; }
check "9 evenements recus" nine
check "ordre correct pour chaque reservation" order4x
check "chaque reservation dans un seul terminal" one_reader_per_key booking-40 booking-41 booking-42
stop $T1; until_ok 20 members_are 1; N=$(wc -l < "$OUT/t2")
printf '%s\n' 'booking-40:{"suite":1}' 'booking-40:{"suite":2}' 'booking-40:{"suite":3}' | produce
until_ok 15 lines_at_least "$OUT/t2" suite 3
check "apres l'arret de T1, T2 recoit booking-40" lines_at_least "$OUT/t2" suite 3
check "T2 possede toutes les partitions" all_assigned
stop $T2
finish TP6
