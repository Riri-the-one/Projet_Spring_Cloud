# 06. Plan de fusion GitHub

**Aucun commit, push, merge ou PR n'a été fait.** Chaque étape attend l'accord d'Arij.

## Étapes proposées

1. Relire les changements : `git status` puis `git diff` dans le dossier de reprise.
2. Faire plusieurs commits lisibles :
   1. correctifs : circuit breaker, Payment, notifications, `package-lock.json` ;
   2. TP8 : rôles, réservations de l'organisateur, migration `V4` d'Event ;
   3. TP9 : flux de notifications et Angular ;
   4. TP6 et TP7 : dossier `tp/` ;
   5. pile isolée, tests réels, CI et documentation.
3. Envoyer **seulement** `integration/arij-reprise-tp1-tp9`.
4. Ouvrir une PR vers `integration/salma-groupe`, pas vers `main`.
5. Attendre la CI et l'accord de Salma, Manar et Zainab.
6. Quand le groupe est d'accord, ouvrir la PR de `integration/salma-groupe` vers `main`.

## À décider avec le groupe

| Avec | Sujet | Pourquoi |
| --- | --- | --- |
| Salma | Lire la réservation d'un autre client renvoie maintenant 403 au lieu de 404 | demandé par le TP8 ; un de ses tests a été adapté |
| Salma | Le circuit breaker est réactivé | Feign enveloppe désormais ses erreurs ; deux assertions de `EventClientContractTest` adaptées |
| Salma | Booking crée ses tables avec `ddl-auto=update`, sans Flyway | fonctionne, mais les autres services utilisent des migrations |
| Salma et Manar | `keycloak-js` est remplacé par `angular-auth-oidc-client` | demandé par le TP9 ; fichiers d'authentification modifiés |
| Manar | Migration `V4__add_event_owner_name.sql` | vérifier qu'elle n'a pas une autre `V4` en cours |
| Manar | Client Keycloak `web-frontend` au lieu de `ticketflow-web` | nom imposé par le TP9 ; le realm du groupe n'est pas modifié |
| Zainab | Le dépôt de configuration active le circuit breaker, la configuration native ne le faisait pas | garder les deux cohérents |

## Risques de conflit

Les fichiers les plus exposés si quelqu'un continue de travailler sur `salma-groupe` : `BookingController.java`, `application.properties` de Booking, `customer-space.ts`, `organizer-console.*`, `app.routes.ts`, `auth.service.ts` et `package-lock.json`. En cas de conflit sur `package-lock.json`, garder `package.json` fusionné puis relancer `npm install`.
