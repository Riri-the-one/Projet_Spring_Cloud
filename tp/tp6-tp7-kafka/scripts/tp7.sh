#!/bin/bash
# TP7 - Kafka Streams : PipeDemo (sans etat) et WordCountDemo (avec etat).
. /tp/lib.sh
BS=localhost:19092
IN=streams-plaintext-input
WC=org.apache.kafka.streams.examples.wordcount.WordCountDemo
topics() { ./kafka-topics.sh --bootstrap-server $BS "$@"; }
say()    { printf '%s\n' "$1" | ./kafka-console-producer.sh --bootstrap-server $BS --topic $IN; }
group()  { ./kafka-consumer-groups.sh --bootstrap-server $BS --describe --group "$1" 2>&1; }
stream() { exec ./kafka-run-class.sh "$1"; }
running(){ [ "$(group "$1" | awk -v g="$1" '$1==g && $7!="-"' | wc -l)" -ge "$2" ]; }
reset()  { ./kafka-streams-application-reset.sh --bootstrap-server $BS --application-id "$1" --input-topics $IN; }
has()    { grep -qx "$1" "$OUT/count"; }

title "Preparation"
check "kafka-streams-examples-4.0.0.jar present" [ -f /opt/kafka/libs/kafka-streams-examples-4.0.0.jar ]
check "libstdc++ installee (RocksDB)" [ -e /usr/lib/libstdc++.so.6 ]
for a in streams-pipe streams-wordcount; do ./kafka-consumer-groups.sh --bootstrap-server $BS --delete --group $a >/dev/null 2>&1; rm -rf /tmp/kafka-streams/$a; done
for t in $(topics --list | grep '^streams-'); do topics --delete --topic "$t"; done
for t in $IN streams-pipe-output; do topics --create --if-not-exists --topic $t --partitions 3 --replication-factor 1; done
topics --create --if-not-exists --topic streams-wordcount-output --partitions 3 --replication-factor 1 --config cleanup.policy=compact

title "Exercice A - PipeDemo (sans etat)"
stream org.apache.kafka.streams.examples.pipe.PipeDemo > "$OUT/pipe.log" 2>&1 & APP=$!
until_ok 40 running streams-pipe 3
./kafka-console-consumer.sh --bootstrap-server $BS --topic streams-pipe-output --from-beginning > "$OUT/pipe" 2>/dev/null & C=$!
say PaymentSucceeded; say PaymentFailed
until_ok 20 lines_at_least "$OUT/pipe" Payment 2; cat "$OUT/pipe"
check "les 2 messages sont recopies tels quels" [ "$(sort "$OUT/pipe" | tr '\n' ' ')" = "PaymentFailed PaymentSucceeded " ]
stop $C $APP

title "Exercice B - WordCountDemo (avec etat)"
# Le TP demande de compter ces deux seules lignes : on repart d'un topic d'entree vide.
topics --delete --topic $IN; until_ok 15 bash -c "! ./kafka-topics.sh --bootstrap-server $BS --list | grep -qx $IN"
topics --create --topic $IN --partitions 3 --replication-factor 1
stream $WC > "$OUT/wc.log" 2>&1 & APP=$!
until_ok 60 running streams-wordcount 6
./kafka-console-consumer.sh --bootstrap-server $BS --topic streams-wordcount-output --from-beginning --property print.key=true \
  --property key.separator=" : " --property value.deserializer=org.apache.kafka.common.serialization.LongDeserializer > "$OUT/count" 2>/dev/null & C=$!
say 'PaymentSucceeded PaymentSucceeded PaymentFailed'
until_ok 30 lines_at_least "$OUT/count" ' : ' 3; echo "-- apres la ligne 1"; cat "$OUT/count"
check "paymentsucceeded 1 puis 2, paymentfailed 1" [ "$(grep -c '^paymentsucceeded' "$OUT/count"):$(grep '^paymentsucceeded' "$OUT/count" | tail -1):$(grep '^paymentfailed' "$OUT/count")" = "2:paymentsucceeded : 2:paymentfailed : 1" ]
say 'PaymentSucceeded BookingCancelled'
until_ok 30 lines_at_least "$OUT/count" ' : ' 5; echo "-- apres la ligne 2"; cat "$OUT/count"
check "paymentsucceeded : 3" has 'paymentsucceeded : 3'
check "bookingcancelled : 1" has 'bookingcancelled : 1'

title "Observer l'interieur"
topics --list | grep streams-wordcount | tee "$OUT/int"
check "topic changelog present" grep -q 'changelog$' "$OUT/int"
check "topic repartition present" grep -q 'repartition$' "$OUT/int"
# "-" = aucun offset valide : accepte seulement si la partition est vide. Streams valide toutes les 30 s.
lag0() { group streams-wordcount > "$OUT/g"; [ "$(awk '$1=="streams-wordcount"{n++; l=($6=="-" ? $5 : $6); if(l!="0") b=1} END{print n+0":"b+0}' "$OUT/g")" = "6:0" ]; }
until_ok 40 lag0; cat "$OUT/g"
check "6 partitions suivies, aucun retard" lag0

title "Redemarrer sans perdre les compteurs"
stop $APP; echo "WordCountDemo arrete, puis relance"
rm -rf /tmp/kafka-streams/streams-wordcount; echo "Etat local supprime : seule la sauvegarde changelog peut restaurer le compteur"
stream $WC > "$OUT/wc2.log" 2>&1 & APP=$!
say PaymentFailed
until_ok 80 has 'paymentfailed : 2'; cat "$OUT/count"
check "paymentfailed : 2 (etat restaure depuis le changelog)" has 'paymentfailed : 2'
check "paymentfailed : 1 n'est pas reemis" [ "$(grep -cx 'paymentfailed : 1' "$OUT/count")" -eq 1 ]
stop $C $APP

title "Nettoyage de l'application"
echo "Le groupe Streams reste actif jusqu'a l'expiration de sa session (45 s au plus)."
idle() { ! running streams-wordcount 1; }; until_ok 70 idle
reset streams-wordcount; RC=$?
rm -rf /tmp/kafka-streams/streams-wordcount
topics --delete --topic streams-wordcount-output
topics --list | tee "$OUT/end"
check "reinitialisation reussie" [ $RC -eq 0 ]
check "plus aucun topic streams-wordcount" bash -c "! grep -q streams-wordcount $OUT/end"
finish TP7
