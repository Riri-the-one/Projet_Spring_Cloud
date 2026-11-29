# Booking → Event

Dans le realm `ticketflow`, Booking s’authentifie avec le client confidentiel
`ticketflow-booking-service` et le grant `client_credentials`. Le mapper du
client ajoute l’audience `event-service`. Aucun rôle métier n’est requis.

| Paramètre local | Valeur |
| --- | --- |
| Token endpoint depuis Docker | `http://keycloak:8080/realms/ticketflow/protocol/openid-connect/token` |
| Token endpoint depuis Windows | `http://localhost:8180/realms/ticketflow/protocol/openid-connect/token` |
| Issuer attendu par Event | `http://localhost:8180/realms/ticketflow` |
| URL interne | `http://event-service:8082/internal/events/{eventId}/seat-holds/{requestId}` |

### Activer un realm persistant

Un import au démarrage ignore les realms déjà présents. Depuis la racine du
dépôt sous Windows, lancer `./tools/Initialize-BookingEventClient.ps1` avec
Keycloak accessible sur le port 8180. À l’invite masquée, saisir un access
token administrateur temporaire autorisé à créer et consulter les clients et
leur compte de service dans `ticketflow`. Le script crée le client absent à
partir du JSON versionné, réutilise son secret et vérifie la signature RS256,
l’issuer, l’audience, l’expiration et la correspondance entre le `sub` et
l’identifiant du compte de service. Si le contrôle échoue sur un client déjà
utilisé, l’administrateur doit examiner ses flux, scopes et mappers avant
toute correction.

Le script écrit le secret chiffré par Windows DPAPI pour l’utilisateur courant
dans `infra/.env.booking-secret.dpapi`. Transmettre le secret à Salma par un
partage nominatif dans le gestionnaire de mots de passe de l’équipe. Le fichier
DPAPI est lié au poste et au compte Windows. Salma injecte le secret dans
Booking via son mécanisme de secrets local.

Le script enregistre aussi le subject vérifié dans `infra/.env.booking-event`.
Ajouter `--env-file infra/.env.booking-event` aux options de la commande Compose
habituelle, en conservant les fichiers Compose et les autres fichiers
d’environnement du déploiement, puis appliquer `up -d --no-deps event-service`.
Un subject vide ferme l’accès technique. Chaque realm a sa propre valeur.

### Appels de Booking

Envoyer un POST au token endpoint en `application/x-www-form-urlencoded`
avec `grant_type=client_credentials` et l’authentification HTTP Basic du
client. Présenter l’access token à Event avec `Authorization: Bearer <access_token>`.
Utiliser PUT avec `Content-Type: application/json` et `{"quantity":1}` pour
bloquer une place. Réutiliser le même `requestId` en cas de retry. DELETE
sur la même URL libère le blocage. Le succès renvoie 204 et une capacité
insuffisante renvoie 409.
