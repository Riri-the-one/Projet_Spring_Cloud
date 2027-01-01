# Réservation et paiement simulé

## Préparer la démonstration

Utiliser Java 21 et Node 22.12+ ou 24. Depuis la racine du projet, vérifier les modules puis construire Angular.

```sh
bash mvnw -pl services/api-gateway,services/booking-service,services/payment-service -am test
(cd frontend && npm ci --legacy-peer-deps && npm run build)
```

Le profil Customer doit correspondre au compte Keycloak connecté. L’espace client propose de le créer si GET /api/customers/me répond 404. Booking résout ensuite le client côté serveur avec le JWT. Le prix provient de la fiche Event et reste fixé pour la commande.

## Intégration dans la pile du groupe

Les commandes suivantes supposent que PostgreSQL est initialisé par le groupe et que les secrets locaux sont disponibles. Définir PAYMENT_DB_PASSWORD dans le terminal sans l’enregistrer dans Git. Réutiliser le même mot de passe aux démarrages suivants.

```sh
docker compose -f infra/docker-compose.yml -f infra/docker-compose.postgresql.yml \
  --profile postgresql exec -T -e PAYMENT_DB_PASSWORD postgres \
  psql -X -U ticketflow_admin -d postgres < tools/init-payment.sql
```

Le script crée le rôle et la base Payment si nécessaire. Flyway applique les deux migrations au démarrage de Payment. Pour Booking, BOOKING_DB_PASSWORD doit correspondre au fichier booking.password de la pile. Le client technique de Keycloak doit fournir BOOKING_SERVICE_SUBJECT à Event et BOOKING_CLIENT_SECRET à Booking.

Ajouter `-f infra/docker-compose.booking-payment.yml` à la commande Compose du groupe avec les profils postgresql et kafka. Pour les billets, utiliser le profil ticket, les fichiers ticket et ticket-postgresql avec la base Ticket provisionnée, puis le fichier business-kafka avec le fichier notification du groupe. Vérifier que les topics de `infra/kafka/topics.tsv` existent. Ne pas supprimer les volumes.

Ticket écoute sur 8084 et Payment sur 8086 depuis le Mac. Dans Compose, Gateway appelle Payment sur http://payment-service:8084. En lancement IntelliJ, Gateway utilise http://localhost:8086 par défaut. Le navigateur appelle uniquement Gateway via le proxy Angular.

## Démontrer les deux résultats

1. Lancer `npm start` dans frontend et ouvrir http://localhost:4200. Se connecter avec un compte CUSTOMER.
2. Choisir un événement publié, payant, à venir et disposant d’au moins deux places. Créer le profil si demandé, puis réserver une place.
3. Simuler un succès. Utiliser « Actualiser » après quelques secondes pour observer CONFIRMED et le billet. Le paiement et la confirmation passent par Kafka.
4. Faire une deuxième réservation et simuler un refus. Vérifier CANCELLED et l’absence de nouveau billet. Pour vérifier l’expiration, laisser une autre réservation sans paiement pendant 15 minutes puis attendre le passage du planificateur.

## Rejouer le test HTTP

Sur la pile locale de démonstration, fournir un JWT client valide dans CUSTOMER_TOKEN et l’identifiant de l’événement dans EVENT_ID. Ne jamais publier le JWT. Le profil doit déjà exister.

```sh
node tools/test-salma.mjs
```

Le test crée deux commandes réelles de démonstration et conserve un billet. Il répète chaque requête en parallèle, vérifie les identifiants retournés, puis consulte les commandes et les billets via Gateway. Le chemin attendu en cas de succès est BookingCreated → PaymentSucceeded → BookingConfirmed → émission du billet. En cas de refus, PaymentFailed entraîne BookingCancelled.

## Mise à jour du Mac avec une pile ticketflow-arij existante

Depuis la racine, avec Docker Desktop et les dépendances de la pile déjà démarrées, lancer `bash tools/start-salma.sh`. Ce script nécessite les deux conteneurs existants et les images Java 21 du projet avec /app/app.jar. Il lance les tests Maven, réutilise les paramètres de connexion locaux sans les afficher et recrée uniquement Booking et Payment avec les JAR de cette branche montés en lecture seule. Les volumes de données sont conservés. Garder les deux JAR en place pour les redémarrages. Pour vérifier uniquement la configuration, ajouter `--check`.

Après démarrage, tester une nouvelle réservation avec le compte client. La page interroge les services toutes les trois secondes pendant environ trente secondes après le paiement. Les commandes expirées ne sont pas reconfirmées. Le script `bash tools/check-salma.sh` affiche les derniers statuts, les dates de publication Kafka, les billets et le retard du consommateur Booking sans modifier les données.
