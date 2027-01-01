# 01. État actuel de TicketFlow

Reprise du 26 décembre 2026, puis préparation de la fusion vers `main` (document 06).

| Élément | Valeur |
| --- | --- |
| Branche finale | `integration/ticketflow-final-main` |
| Point de départ | `origin/integration/salma-groupe`, commit `702a868` (26 décembre) |
| Pile Docker | projet `ticketflow-reprise`, avec ses propres volumes |
| Broker des TP6 et TP7 | projet `ticketflow-tp-kafka`, séparé de l'application |

## Où en était le projet

La base du groupe contenait déjà les services, l'Outbox, Keycloak, PostgreSQL, les billets et l'espace client. Mesures faites **avant** toute modification :

| Contrôle | Résultat |
| --- | --- |
| `mvnw verify` | 310 tests réussis |
| `npm ci` | échec : `package-lock.json` incomplet |
| Compilation Angular | réussie |
| Tests Angular | 3 réussis, 2 en échec |
| TP6, TP7 | aucun travail trouvé |
| TP8 | sécurité présente, mais pas les comptes ni plusieurs droits demandés |
| TP9 | connexion présente avec `keycloak-js`, sans la bibliothèque, les guards ni la cloche demandés |

## Ce qui a été corrigé ou ajouté

**Défauts de la base du groupe**

1. **TP5 : le circuit breaker ne fonctionnait pas.** Ses seuils étaient écrits, mais `spring.cloud.openfeign.circuitbreaker.enabled=true` n'existait que dans le dépôt Git de configuration (TP3), pas dans la configuration native réellement utilisée. Mesuré : 14 appels à Event arrêté, tous entre 1 et 2 secondes. Après correction : 5 échecs, puis des refus en quelques dizaines de millisecondes.
2. **`npm ci` impossible** pour tout le groupe. Le fichier de verrouillage est réparé et accepté par npm 11.6.2 et 11.10.0.
3. **Payment** n'était ni dans Eureka ni relié à Config Server, et ses erreurs 404 ou 409 devenaient 403. Le correctif existait seulement dans la démonstration locale non publiée ; il est repris ici.
4. **Un paiement refusé produisait deux notifications.** Le correctif existait seulement dans la branche locale `integration/arij-salma-kafka-e2e`. Ce correctif avait lui-même un défaut : une annulation demandée par le client bloquait ensuite toutes les notifications. Les deux cas sont corrigés et testés.

5. **La gateway perdait ses routes avec le dépôt de configuration du TP3.** `api-gateway.yml` n'y déclare que `customer-service` et remplaçait toute notre liste : `/api/events` répondait 404. Corrigé d'abord en donnant la priorité aux routes versionnées ; depuis le 01/01/2027, les routes Git priment et les autres restent en secours (`RemoteConfigurationTest`).
6. **Des envois de notification étaient parfois sautés.** L'heure, plus précise que la base, était arrondie vers le haut et l'envoi paraissait trop tôt. Test reproduit en échec environ une fois sur deux, puis 0 échec sur 3000 répétitions.

**Travail demandé par les TP**

- TP6 et TP7 : broker isolé et exercices automatisés dans `tp/tp6-tp7-kafka`.
- TP8 : comptes salma, youssef, karim, amina ; droits de l'administratrice ; 403 sur la réservation d'un autre client.
- TP9 : bibliothèque OIDC, guards, page « Accès refusé », messages d'erreur, cloche en temps réel, réservations reçues par l'organisateur, nom de l'organisateur pour l'administratrice.
- Un job Angular dans la CI.

## Travaux précédents de Codex

- La dernière session Codex trouvée sur TicketFlow date du **30 novembre 2026, 09:07**.
- Le prompt TP6 à TP8 **n'a pas été exécuté, d'après les traces de cet ordinateur** : aucune session de décembre ne le contient, aucun fichier `PipeDemo` ou `WordCountDemo` n'existait, et rien n'a été modifié après le 1er décembre dans les deux dossiers TicketFlow. Une exécution sur une autre machine ne laisserait pas de trace ici.
- Les travaux de Codex non publiés (`target\ticketflow-demo` et `Projet_Spring_Cloud-arij-salma-kafka-e2e`) sont intacts.
