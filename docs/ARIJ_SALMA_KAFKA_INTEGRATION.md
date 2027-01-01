# Intégration Kafka Arij et Salma

## Périmètre et révisions

Worktree local `Projet_Spring_Cloud-arij-salma-kafka-e2e`, à côté du dépôt
principal, sur la branche `integration/arij-salma-kafka-e2e`.
Le worktree principal était propre. Les deux autres worktrees présents ont été conservés.
Aucun `AGENTS.md` applicable n’a été trouvé.

| Révision après `git fetch origin` | Commit | Intégration |
| --- | --- | --- |
| `origin/main` | `b3368db7c8c24a8eff16ebef067574fb761233e3` | Base |
| `origin/feature/salma-kafka` | `d900fddcbfa5af6c667eddd2462d7b381479e8d7` | Avance rapide depuis la base |
| [PR 21](https://github.com/Riri-the-one/Projet_Spring_Cloud/pull/21) | `d2699a3eae46cf2db176956a70a365514c38594d` | Fusion locale `cfb7e0c` |
| [PR 23](https://github.com/Riri-the-one/Projet_Spring_Cloud/pull/23) | `c4d0367f92c5023a6e2b6740c09cc80901940f30` | Fusion locale `99f8756` |

Les deux PR étaient ouvertes et fusionnables au moment de la lecture. Les trois
intégrations locales se sont faites sans conflit. Le code de Salma couvre Booking
et Payment et dépend des API de Customer et Event déjà présentes sur la base.
La PR 21 ajoute les consommateurs et migrations Ticket et Notification. La PR 23
fournit le client et le provisionnement Keycloak nécessaires au blocage de places.

## Contrats observés dans le code producteur

Les producteurs affectent un UUID à chaque événement, stockent l’enveloppe en
Outbox, et réutilisent son UUID au renvoi. La version du schéma vaut 1.
`source` est `booking-service` ou `payment-service`. `occurredAt` provient
d’un `Instant` côté producteur. La clé Kafka et `aggregateId` sont tous deux
le `bookingId` décimal. `data.bookingId` et `data.customerId` sont numériques.
Payment copie le customerId retourné par Booking. Booking le résout via Customer
à partir de l’identité JWT. Payment utilise le bookingId comme `correlationId`.
Booking propage cette corrélation pour la confirmation ou l’annulation après
paiement. Les autres transitions Booking utilisent l’identifiant de réservation.

Le schéma commun rend `aggregateVersion` facultatif. Les consommateurs métier
l’exigent et le producteur le fournit. Le contrat d’infrastructure proposait
des noms pointés et autorisait un agrégat Payment distinct. Les implémentations
de cette intégration utilisent les noms PascalCase et un agrégat Booking sur les
deux topics. Le contrat Ticket de `BookingConfirmed` est conservé.

| Événement | Version d’agrégat et données | Traitement |
| --- | --- | --- |
| `PaymentSucceeded` | 1, `status=SUCCEEDED`, `paymentId` numérique, montant | Booking verrouille la ligne, contrôle customerId et montant, confirme et stocke son Outbox dans la même transaction. Notification ne produit aucun message à partir de cet événement. |
| `PaymentFailed` | 1, `status=FAILED`, `paymentId` numérique, montant, `failureCode=PAYMENT_DECLINED` | Booking annule ou expire selon l’état. Notification crée un avis d’échec quand Payment fait autorité. |
| `BookingConfirmed` | 2, `status=CONFIRMED`, `paymentStatus=SUCCEEDED`, `paymentId` textuel, `lines` | Ticket émet par quantité et Notification enregistre la confirmation. Salma produit une ligne par réservation, avec `lineId=line-<bookingId>`, l’ID Event numérique et `validUntil` égal au début de l’événement en UTC. |
| `BookingCancelled` | 2, `status=CANCELLED`, enrichi avec `paymentStatus=FAILED` et `paymentId` textuel si causé par un refus | Ticket journalise l’annulation et bloque une éventuelle confirmation tardive. Notification conserve les annulations ordinaires. En mode `payment`, le refus est notifié par `PaymentFailed` et son annulation corrélée ne déclenche pas de second envoi. |
| `BookingExpired` | 2, `status=EXPIRED`, `expiresAt` lorsque disponible | Hors contrat Ticket et Notification. Aucun billet ni notification prévu. |

## Corrections et décisions de fusion

**Arij.** Le changement Notification utilise l’autorité configurée pour éviter
le double avis `FAILURE` et `CANCELLATION` pour un même refus. Le test de contrat
reprend les champs lus dans les deux événements et les rejoue. Les modes
`off` et `booking` continuent à prendre en charge les annulations. La règle
doit être validée en équipe avant activation. Le canal simulé et l’inbox
existante assurent l’envoi et la déduplication par UUID. Ticket déduplique
également par réservation et empreinte. Des confirmations distinctes avec de
nouveaux UUID pourraient créer plusieurs notifications. L’Outbox conserve
normalement son UUID. Une garantie métier au-delà de cet UUID nécessite une
clé d’idempotence convenue avec Salma.

**Salma.** Les sujets ci-dessous sont à valider avec Booking et Payment.

- Ajouter le pilote PostgreSQL, un profil et des migrations Booking. Le POM et
  le profil Config Server fournis utilisent H2. Le scénario précharge le
  pilote JDBC du cache Maven et limite le DDL Hibernate à une base de test.
- `PaymentEventConsumer` n’a pas de quarantaine durable. Après les retries,
  le gestionnaire Spring Kafka par défaut journalise puis récupère
  l’enregistrement. Le profil Ticket a mis sur le broker dédié des
  `PaymentSucceeded` sans `data.status` valides pour son propre scénario.
  Le vrai Booking les a refusés avec `Invalid payment status` et a atteint
  la limite de neuf retries. Couvrir aussi l’épuisement causé par une panne
  PostgreSQL et distinguer le rejet définitif de l’erreur transitoire. Le
  consommateur ne vérifie pas `correlationId` avant de le propager. Une
  confirmation qui en hérite une valeur absente serait rejetée en aval.
- `PaymentService.pay` admet un paiement juste avant expiration, puis
  `PaymentEventHandler.handleSuccess` compare l’échéance à l’instant de
  consommation. Une panne Kafka au-delà de l’échéance peut donc laisser
  Payment en `SUCCEEDED` et Booking en `EXPIRED`. Définir l’arbitrage de
  l’échéance et la compensation avant activation.
- Après expiration et avec le même client Customer autorisé, Payment a
  renvoyé HTTP 403 alors que `PaymentService.pay` lève 409 pour une Booking
  non `PENDING`. `PaymentSecurityConfig` refuse les chemins hors API et ne
  prévoit pas le dispatch d’erreur. Vérifier ce dispatch et ajouter un test
  HTTP qui exige 409 pour une réservation expirée.

**Configuration de déploiement.** La pile isolée utilise PostgreSQL 18.7,
Kafka 4.4.0, Keycloak 26.8.2 et Java 21. L’issuer de test est
`http://127.0.0.1:48181/realms/ticketflow`. En Compose, l’issuer public et le
JWKS interne sont distincts. Le subject provient du compte de service du realm
isolé. Le client et l’audience proviennent de la PR 23. Les fichiers locaux de
secrets de test restent dans `target/isolated`. La copie de realm de test
autorise le grant par mot de passe pour les utilisateurs de fixture.
L’application Event configure une audience JWT globale `event-service` alors
que son API publique vérifie `ticketflow-api`. Le scénario retire le filtre
global sur l’instance de test. Les deux chaînes de sécurité appliquent chacune
leur audience. Corriger la configuration Event et vérifier les deux chaînes
ensemble avant déploiement. Ticket et Payment ont tous deux le port local
8084 par défaut. Payment n’a ni service Compose ni route Gateway dans les
révisions intégrées. Le service Compose Booking doit recevoir
`CUSTOMER_SERVICE_URL=http://customer-service:8081`,
`EVENT_SERVICE_URL=http://event-service:8082`,
`BOOKING_TOKEN_URL=http://keycloak:8080/realms/ticketflow/protocol/openid-connect/token`,
les paramètres JWT, `SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092` et le secret
injecté localement. Le scénario utilise les API de service sur des ports dédiés.

## Résultats exécutés

| Exécution | Résultat |
| --- | --- |
| Reactor `mvnw verify` | 305 tests réussis, aucun échec ni test ignoré. Les 28 tests Booking sont inclus. Le module Payment compile et ne contient aucun test Maven autonome. |
| `postgresql-it,notification-it` | 31 tests IT Ticket et 21 Notification réussis. Le profil a également exécuté 54 tests standard Ticket et 47 Notification, dont les deux nouveaux cas du contrat d’échec. |
| IT Ticket et Notification | Quarantaine durable, rollback PostgreSQL sans émission partielle ni validation anticipée d’offset pour Ticket, traitement après reprise du listener et rejeu via Kafka. |
| Compose `config --quiet` | Overlay Kafka valide. Overlay Event valide avec le Compose de base et l’overlay PostgreSQL. |
| Premier scénario métier abouti jusqu’à l’expiration | JWT hors audience et compte non autorisé refusés, stock insuffisant refusé, deux billets et un avis sur succès, aucun doublon au rejeu, quarantaine, un seul avis sur échec. L’assertion HTTP 409 après expiration a échoué sur HTTP 403. |
| Scénario E2E final | Code de sortie 0 et six contrôles réussis. La publication Payment a échoué pendant la suspension du broker, puis le même UUID a été publié après reprise. Deux billets, un reçu de notification simulée, aucun doublon après deux rejeux et deux quarantaines durables vérifiées par hash. Le refus et l’expiration ont libéré leurs places. La réservation expirée a produit `BookingExpired` et le paiement a renvoyé HTTP 403, sans ligne Payment, Outbox Payment ni billet. |

Les premières relances ont corrigé le démarrage du scénario isolé. Customer,
Ticket et Notification exigent un Config Server. La pile de test fournit
Config Server natif et Eureka sur des ports propres. Le test technique
Notification exige également son topic probe. Le profil complet a réussi
une fois ce topic provisionné.

Avant fusion, faire approuver l’autorité de notification, traiter le risque de
perte côté Booking, décider du comportement lors d’un paiement tardif,
corriger le statut HTTP d’expiration et valider la configuration Event et
Payment dans la pile de déploiement. Rejouer ensuite le scénario sur une
instance dédiée avec les profils de production prévus.

## Reproduire

Compiler avec Java 21 depuis ce worktree.

```powershell
.\mvnw.cmd -B -ntp verify
```

Créer des conteneurs dédiés `arij-salma-e2e-kafka-1`, `arij-salma-e2e-pg`
et `arij-salma-e2e-oidc`. Vérifier au préalable que les ports 39092, 45433,
48181, 48081 à 48086, 48761 et 48888 sont libres. Pour Kafka, démarrer le
Compose isolé puis provisionner les topics.

```powershell
$env:TICKETFLOW_KAFKA_PORT='39092'
docker compose -p arij-salma-e2e -f infra/docker-compose.kafka.yml --profile kafka up -d
docker exec arij-salma-e2e-kafka-1 bash /opt/ticketflow-kafka/init-topics.sh
docker exec arij-salma-e2e-kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --create --if-not-exists --topic ticketflow.infra.notification.probe.v1 --partitions 1 --replication-factor 1
```

Exposer PostgreSQL sur `127.0.0.1:45433` et créer les six bases et rôles
propriétaires `ticketflow_booking`, `ticketflow_payment`, `ticketflow_event`,
`ticketflow_customer`, `ticketflow_ticket` et `ticketflow_notification`.
Enregistrer les mots de passe aléatoires dans `target/isolated/<domaine>.secret`
sans saut de ligne. Copier le realm de la PR 23 dans
`target/isolated/ticketflow-realm.json` et activer `directAccessGrantsEnabled`
pour le client de test `ticketflow-web` dans cette copie. L’importer au
démarrage du Keycloak dédié, exposé sur `127.0.0.1:48181`, avec un
administrateur éphémère `integration-admin` et son mot de passe aléatoire
dans `target/isolated/kc.secret`. Le script lit le secret généré par ce
Keycloak en mémoire et obtient les jetons de test sans les afficher.

```powershell
$driver = Get-ChildItem "$env:USERPROFILE/.m2/repository/org/postgresql/postgresql" -Recurse -Filter 'postgresql-*.jar' |
    Where-Object Name -NotLike '*-sources.jar' | Select-Object -Last 1
.\tools\Test-ArijSalmaKafka.ps1 -PostgresqlDriver $driver.FullName
```

Pour les profils Maven, exécuter la commande suivante avec un broker réservé
aux profils ou après le scénario E2E. Ces profils publient des fixtures sur
les topics métier. Configurer les variables comme dans le
[guide Kafka métier](ARIJ_BUSINESS_KAFKA_INTEGRATION.md), en utilisant des
schémas aléatoires, les deux fichiers secrets Ticket et Notification et le
port PostgreSQL dédié 45433.

```powershell
.\mvnw.cmd -B -ntp -pl services/ticket-service,services/notification-service -Ppostgresql-it,notification-it verify
```
