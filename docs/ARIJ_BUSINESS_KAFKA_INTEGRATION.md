# Kafka métier pour Ticket et Notification

**PRÊT.** Les deux adaptateurs réutilisent l'émission transactionnelle de Ticket et l'inbox durable de Notification. Ils sont désactivés par défaut. La migration Ticket V3 ajoute le journal des rejets.

**PROVISOIRE.** Les champs et règles ci-dessous sont des propositions à valider. L'enveloppe v1 exige un UUID canonique, une version d'agrégat positive et des dates UTC. La clé Kafka et l'aggregateId doivent tous deux correspondre à la représentation décimale de data.bookingId. La lecture refuse les champs requis absents, les conversions implicites, les clés JSON dupliquées, les valeurs après l'objet et les versions inconnues. Les extensions JSON restent permises par le schéma commun.

| Service et groupe | Topic | Traitement |
| --- | --- | --- |
| Ticket · `ticketflow-ticket-business-v1` | `ticketflow.booking.events.v1` | `BookingConfirmed` émet un billet par place pour CONFIRMED et SUCCEEDED via TicketIssuanceService. |
| Ticket · même groupe | Booking | `BookingCancelled` avec data.status=CANCELLED et un customerId positif place une réservation en attente de décision. |
| Notification · `ticketflow-notification-business-v1` | Booking | Enregistre une confirmation avec CONFIRMED, SUCCEEDED et paymentId, ou une annulation avec CANCELLED. |
| Notification · même groupe | Booking ou `ticketflow.payment.events.v1` | `BookingPaymentFailed` ou `PaymentFailed`, avec data.failureCode non vide de 64 caractères maximum. Une seule source fait autorité. |

Le topic `ticketflow.ticket.events.v1` est réservé aux futurs événements émis par Ticket. La notification de confirmation observe Booking. Elle peut être disponible avant les billets puisque les deux groupes progressent indépendamment.

## Persistance, reprises et ordre

- Les offsets sont gérés en mode RECORD avec auto-commit désactivé. Le listener revient après le commit de l'émission, de l'inbox ou de la quarantaine. Un crash entre commit et acquittement provoque un rejeu. Ticket déduplique par réservation et empreinte canonique, même avec un nouvel UUID. Notification réutilise la déduplication par UUID et la vérification du contenu normalisé.
- Les formats invalides, types hors contrat et conflits sont journalisés avec les coordonnées Kafka, un hash et un motif. Les charges brutes restent accessibles sur le broker pendant sa rétention. Les erreurs de stockage sont retentées par cycles de trois tentatives espacées d'une seconde. Si le rejet lui-même ne peut être persisté, le cycle recommence et laisse l'offset en attente. Les avertissements donnent la partition et l'offset. Une erreur persistante nécessite une intervention sur le stockage.
- Booking doit conserver la même clé et la même partition pour une réservation. Une confirmation divergente ne modifie pas un lot existant. Une annulation reçue en premier laisse un marqueur durable sans expiration automatique et bloque une confirmation tardive. Une annulation reçue après émission ne change pas les billets, qu'ils soient ISSUED, USED, VOIDED ou EXPIRED. La révocation, les remboursements et la réouverture restent à définir. Ticket n'intervient pas sur le stock.
- Notification conserve des faits individuels sans projeter un état courant. Les topics Booking et Payment n'ont pas d'ordre global. Avant activation, valider le traitement des échecs anciens, des tentatives ultérieures et l'ordre d'affichage attendu. Un changement d'autorité suivi d'un rejeu de la même période exige un point de coupure convenu ou une identité de tentative commune.

## Activation après validation

Conserver les valeurs par défaut pour la démonstration. Le profil `postgresql`, les comptes par domaine et les migrations Flyway sont requis. Provisionner les topics et renseigner `KAFKA_BOOTSTRAP_SERVERS` avec `kafka:9092` dans Docker ou `127.0.0.1:29092` depuis Windows.

| Paramètre | Par défaut | Valeur pour validation isolée |
| --- | --- | --- |
| `TICKETFLOW_TICKET_BUSINESS_ENABLED` | `false` | `true` |
| `TICKETFLOW_NOTIFICATION_INGRESS` | `off` | `business` |
| `TICKETFLOW_NOTIFICATION_BUSINESS_ENABLED` | `false` | `true` |
| `TICKETFLOW_NOTIFICATION_FAILURE_AUTHORITY` | `off` | `booking` ou `payment` après décision |

Le champ JSON source contrôle la cohérence du contrat. L'authentification repose sur Kafka et les ACL du broker. Le broker local utilise PLAINTEXT. Avant activation hors environnement dédié, contrôler les droits d'écriture, la rétention et les offsets de départ. Un nouveau groupe lit à partir du plus ancien offset disponible. Les routes Gateway et les vérifications JWT s'appliquent comme avant. Le mode probe conserve son topic et son garde-fou de schéma.

## Vérification

**TESTÉ le 28 novembre 2026.** Le reactor standard a réussi ses 283 tests, dont 20 nouveaux cas Ticket et Notification. Les profils dédiés ont réussi 31 tests d'intégration Ticket et 21 Notification avec PostgreSQL 18.7 et Kafka 4.4.0. Le test Ticket injecte une erreur PostgreSQL à l'insertion du deuxième billet, vérifie l'absence de lot partiel et d'acquittement prématuré, puis contrôle l'émission et la relivraison après redémarrage du listener. Le test Notification vérifie l'inbox, la quarantaine, la reprise après arrêt du listener, le rejeu et les trois tentatives du canal simulé.

Un essai complémentaire sur un second broker temporaire a confirmé la reprise réseau. Après une publication de référence, le broker a été suspendu jusqu'au timeout observé dans le consommateur. Le même processus Ticket a émis les trois billets d'une nouvelle confirmation après la reprise.

```powershell
.\mvnw.cmd -B -ntp verify
.\mvnw.cmd -B -ntp -pl services/ticket-service,services/notification-service -Ppostgresql-it,notification-it verify
```

Pour la deuxième commande, provisionner un broker Kafka 4.4.0 dédié sur `127.0.0.1:39092`, avec les deux topics métier ci-dessus et le topic `ticketflow.infra.notification.probe.v1`. Renseigner `BUSINESS_KAFKA_TEST_BOOTSTRAP` et `NOTIFICATION_KAFKA_BOOTSTRAP` avec cette adresse. Dans un PostgreSQL 18 dédié, créer les bases et comptes `ticketflow_ticket` et `ticketflow_notification`. Fournir des schémas aléatoires `ticket_test_<32 hex>` et `notification_test_<32 hex>` via `TICKET_TEST_SCHEMA` et `NOTIFICATION_TEST_SCHEMA`, les deux URLs JDBC sans paramètre via `TICKET_DATABASE_URL` et `NOTIFICATION_DATABASE_URL`, et les deux chemins de fichiers secrets via `TICKET_DATABASE_SECRET_FILE` et `NOTIFICATION_SECRET_FILE`. Définir également `TICKET_TEST_MARKER` et `NOTIFICATION_TEST_MARKER` sur deux nouveaux fichiers dans un répertoire de test existant. Les profils utilisent ces seuls schémas pour les fixtures.

## Bloqué par Salma

1. Fournir les enveloppes émises par les vrais producteurs, avec identité Customer résolue côté Booking, clés, versions, dates et règles d'admission du paiement.
2. Confirmer les lignes, les quantités et validUntil. Valider la publication post-commit par outbox et la stabilité de l'UUID et du contenu au rejeu.
3. Choisir l'autorité d'échec, l'identifiant de tentative et les codes autorisés. Définir l'annulation après paiement, le remboursement, le cas du billet utilisé et la réouverture.
4. Rejouer une vraie confirmation après paiement dans une pile dédiée. Activer les deux consommateurs dans cette pile, contrôler les billets, la notification et les offsets, puis soumettre les preuves à la revue du groupe.

Les [contrats Ticket](ARIJ_TICKET_BOOKING_CONTRACT.md) et [Notification](ARIJ_NOTIFICATION_CONTRACTS.md) détaillent les propositions du groupe.
