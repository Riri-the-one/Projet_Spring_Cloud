# 04. Tests et preuves

Tous ces contrôles ont été réellement exécutés le 26 décembre 2026 sur cet ordinateur.

## Résultats finaux

| Contrôle | Avant la reprise | Après |
| --- | --- | --- |
| Tests Maven, neuf modules | 310 réussis | **326 réussis**, 0 échec, 0 ignoré |
| `npm ci` | échec | réussi |
| Compilation Angular | réussie | réussie, un avertissement de taille (517 Ko pour 500 Ko conseillés) |
| Tests Angular | 3 réussis, 2 échecs | **17 réussis** |
| Parcours réel avec panne d'Event | n'existait pas | **55 contrôles, 0 échec** |
| TP9 dans Edge | n'existait pas | **15 étapes, 0 échec** |
| TP3 | déjà validé en novembre | rejoué, réussi |
| TP6 | aucun | 0 échec |
| TP7 | aucun | 13 contrôles, 0 échec |

## Parcours réel

Fichier `preuves/parcours-complet.txt`, produit par `tools/test-reprise.mjs` sur les vrais services, Kafka, Keycloak et PostgreSQL.

| Cas demandé | Résultat |
| --- | --- |
| Création, réservation, paiement, confirmation Kafka, billets, notification | réussi, notification reçue en direct |
| Paiement refusé | réservation annulée, place rendue, aucun billet, une seule notification |
| Annulation par le client | notification reçue |
| Expiration réelle | statut `EXPIRED`, places rendues, paiement tardif refusé (409) |
| Dernière place et concurrence | 8 demandes pour 3 places : 3 acceptées, 5 refusées |
| Rejeu des messages Kafka | aucun billet ni notification en double |
| Double paiement, double clic | même paiement et même réservation renvoyés |
| Droits | sans jeton 401, mauvais rôle 403, réservation d'un autre 403, jeton falsifié 401 |
| CORS | accepté pour `localhost:4200`, refusé pour `evil.example` |
| Event arrêté | 503 à chaque appel ; circuit ouvert après 5 échecs ; reprise automatique |

L'expiration a été observée avec un événement qui commence 45 secondes plus tard, car une réservation expire au plus tard au début de l'événement. Le délai normal de 15 minutes n'a pas été attendu.

## Échecs rencontrés pendant la reprise

Ils sont notés parce qu'ils ont servi à trouver de vrais défauts.

| Échec observé | Cause | Suite |
| --- | --- | --- |
| Circuit jamais ouvert : chaque appel durait 1 à 2 s | réglage d'activation absent de la configuration native | corrigé, `CircuitBreakerTest` |
| Notifications bloquées après une annulation par le client | correctif de la branche locale : lecture d'un champ absent | corrigé, test ajouté dans `BusinessNotificationListenerTest` |
| Arrêt de Notification retardé de 30 s | flux SSE encore ouverts | fermés à l'arrêt |
| TP6 : 1 contrôle sur 36 au premier passage | mon test lisait le groupe pendant un rééquilibrage | test corrigé, puis 0 échec |
| TP9 : 1 étape sur 15 au premier passage | mon test cherchait un lien ambigu | test corrigé, puis 0 échec |

## Ce qui n'a pas été testé

- La CI sur GitHub, puisque rien n'est envoyé.
- Un autre navigateur qu'Edge et un vrai téléphone.
- Plusieurs exemplaires du même service. La cloche garde ses connexions en mémoire : avec deux Notification, il faudrait relayer les messages entre elles.
- La mise à jour d'une ancienne base du groupe vers la migration `V4` ; elle a été appliquée sur une base neuve.

## Fichiers de preuve

`preuves/tp3.txt`, `tp6.txt`, `tp7.txt`, `tp9-navigateur.txt`, `parcours-complet.txt` et neuf captures dans `preuves/captures/`. Ils ne contiennent ni mot de passe généré ni jeton.
