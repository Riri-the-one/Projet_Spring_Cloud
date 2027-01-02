# Booking et Payment · vérification de la PR #24

Base vérifiée sur `integration/ticketflow-final-main` au commit `7c983e2`.

## Règles et contrôles

- Le contrôleur Booking résout le client depuis le JWT. BookingApiTest vérifie le refus de lecture et d’annulation pour un autre client, les listes du client, les limites de l’organisateur et les droits administrateur.
- CircuitBreakerTest vérifie que les 404 ne déclenchent pas le circuit OpenFeign vers Event et que cinq pannes l’ouvrent. Le client REST de gestion du stock est distinct.
- Payment refuse une nouvelle tentative expirée (HTTP 409). Une tentative déjà enregistrée conserve son résultat. Pour un succès livré à l’échéance ou après, Booking verrouille la réservation, l’expire si nécessaire et inscrit la compensation dans la même transaction. Le traitement de libération reprend les places à rendre, avec la référence de blocage initiale.
- Le message PaymentRefundRequested circule sur `ticketflow.payment.refunds.v1`. Payment verrouille le paiement correspondant aux deux identifiants et vérifie le montant. Un paiement accepté passe à REFUNDED. Une nouvelle livraison reste sans effet. Aucun transfert bancaire réel.
- En cas d’échec de traitement, deux nouvelles tentatives espacées d’une seconde pour les erreurs réessayables, puis envoi vers `ticketflow.booking.payment.dlt.v1` ou `ticketflow.payment.refunds.dlt.v1`. En cas d’échec de publication DLT, le message reste à traiter.

## Mise en route

Avant la première migration, sauvegarder les deux bases et vérifier que la base Booking dédiée correspond aux tables Hibernate de la PR. La baseline 0 exécute V1 sur une base existante. Les tables existantes sont conservées et Hibernate valide la structure. Une ancienne structure incompatible nécessite une migration spécifique.

Depuis la racine, avec Kafka déjà actif dans le projet Docker local de Salma, créer les topics manquants puis reconstruire les JAR.

```sh
docker exec ticketflow-arij-kafka-1 bash /opt/ticketflow-kafka/init-topics.sh
bash mvnw -pl services/booking-service,services/payment-service -am package
```

Relancer Booking et Payment avec les nouveaux JAR et les fichiers Compose de l’équipe. Avec docker-compose.reprise.yml, le service kafka-topics lit le même fichier topics.tsv. Conserver les volumes.

## Vérification

Maven sous Java 21, 131 tests réussis (90 Gateway, 35 Booking, 6 Payment). Le test de libération renforcé a aussi été relancé avec les autres tests de PaymentEventHandler.

```sh
bash mvnw -pl services/api-gateway,services/booking-service,services/payment-service -am test
```

Sur PostgreSQL 17 isolé, la comparaison des lignes triées avant et après Flyway a donné les mêmes empreintes pour 18 réservations et 33 lignes d’outbox. La table seat_inventory était vide. Une seconde exécution n’a appliqué aucune migration, sur la copie comme sur la base neuve.

Scénario de démonstration sur des bases et un broker de test isolés uniquement :

1. Préparer une réservation expirée et un paiement SUCCEEDED de même montant, client et référence.
2. Envoyer sur ticketflow.payment.events.v1 un JSON invalide puis deux fois le même PaymentSucceeded, avec l’identifiant de réservation comme clé.
3. Lire le message invalide dans la DLT Booking. Vérifier les résultats suivants pour la réservation de test 91.

```sql
-- Base Booking
SELECT status FROM bookings WHERE id = 91; -- EXPIRED
SELECT event_type, count(*) FROM booking_outbox WHERE booking_id = 91 GROUP BY event_type;
-- Une seule demande de remboursement et aucun BookingConfirmed.
-- Base Payment
SELECT status FROM payments WHERE booking_id = 91; -- REFUNDED
```

Le test de libération des places utilise un double du client Event. La vérification Kafka porte sur Booking et Payment. Elle ne couvre pas l’application Angular ni la lecture d’un billet par un scanner.
