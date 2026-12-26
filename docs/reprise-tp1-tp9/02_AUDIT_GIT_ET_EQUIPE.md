# 02. Audit Git et contributions de l'équipe

## Branche la plus complète

**`origin/integration/salma-groupe` (`702a868`)**. Vérification : pour chacune des autres branches de GitHub, `git rev-list --count origin/integration/salma-groupe..<branche>` renvoie **0**. Elle contient donc tout ce qui est publié, y compris `main`.

Une seule branche a des commits absents : `integration/arij-salma-kafka-e2e`, qui est **locale** (3 commits). Son correctif de notification est repris ; son document et son script de test ne le sont pas, car le nouveau parcours réel les remplace.

## Qui a fait quoi

| Membre | Contributions constatées dans l'historique |
| --- | --- |
| Arij | Gateway, Docker, Customer, sécurité Keycloak, PostgreSQL, Kafka, Ticket, Notification, audit du TP3 |
| Salma | Booking, Payment, Outbox, Kafka métier, espace client, billets, intégration du groupe |
| Manar | Event Service, stock des places, catalogue et interface Angular, configuration Keycloak d'Angular (certains commits sous le nom `slimi17`) |
| Zainab | dépôt de configuration `Vi0ma/ticketflow-config` utilisé au TP3 |

L'attribution de `slimi17` à Manar et de `Vi0ma` à Zainab est une déduction faite à partir des branches et de vos documents.

## Travail livré par Salma depuis le 30 novembre

- **21 décembre** : finalisation de l'espace client, tests de Booking et de Payment, confirmations Kafka, affichage du rôle, changement de compte.
- **26 décembre** : résultat par commande avec vérification automatique, intégration du catalogue de Manar, masquage des anciennes réservations, billets avec QR, PDF et impression, navigation séparée.

## Sa branche conserve-t-elle les protections ?

| Point | Résultat | Preuve |
| --- | --- | --- |
| Sécurité Keycloak | oui | tests JWT, plus jeton falsifié refusé en réel |
| Consommateurs Kafka Ticket et Notification | oui | billets et notification obtenus en réel |
| Outbox et idempotence | oui | rejeu Kafka sans doublon |
| Capacité des événements | oui | 8 demandes simultanées pour 3 places : 3 acceptées |
| Routes de la gateway | oui, sauf Payment à adresse fixe | corrigé avec `lb://payment-service` |
| PostgreSQL et Docker | oui | six bases séparées, migrations rejouées |
| Circuit breaker (TP5) | **non** | voir le document 01 |

## Éléments préservés

Aucun worktree, volume, conteneur ou fichier existant n'a été supprimé. `main` et les branches des membres n'ont pas été modifiés. Actions visibles sur la machine : Docker Desktop démarré, `git fetch` exécuté, images `apache/kafka:4.0.0` téléchargées, deux projets Docker nouveaux créés.
