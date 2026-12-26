# 03. Validation des TP1 à TP9

« Validé » signifie : le code existe **et** le comportement a été observé pendant cette reprise. Les preuves sont dans `preuves/`.

| TP | Exigences du PDF | Implémenté | Testé | Travail restant |
| --- | --- | --- | --- | --- |
| **1. Gateway** | Route `/api/customers/**` sur 8080, en-tête `X-Served-By`, accès par 8080 et 8081, liste des routes Actuator | Oui, sauf la liste publique des routes, volontairement fermée | `parcours-complet.txt` (200 par 8080 et 8081, en-tête), tests de la gateway | Expliquer cet écart |
| **2. Eureka** | Registre sur 8761, services inscrits, route `lb://` explicite | Oui ; Payment ajouté | `parcours-complet.txt` : sept applications inscrites | Aucun |
| **3. Config Server** | Configuration depuis Git, profil `dev`, passage de v1 à v2 avec `/actuator/refresh` | Oui. La pile complète utilise la configuration native ; le mode Git est démontré à part | `tp3.txt` : vrai dépôt GitHub lu, refresh sans redémarrage | Aucun pour l'exercice |
| **4. OpenFeign** | `EventClient` par nom Eureka, sans adresse fixe ; 404 reste 404 ; délais 2 s et 3 s | Oui ; l'adresse fixe par défaut a été retirée | `EventClientContractTest`, réservations réelles | `EventStockClient` garde une adresse configurée |
| **5. Resilience4J** | Fenêtre 10, minimum 5, seuil 50 %, attente 10 s, 503 puis refus rapide, reprise | Oui, **après correction** : il était inactif | `CircuitBreakerTest` ; `parcours-complet.txt`, section TP5 | Informer Salma |
| **6. Kafka** | Topics, clés, partitions, groupes, retard, rejeu, rétention, compaction, réseau Docker, scénario TicketFlow | Oui, dans `tp/tp6-tp7-kafka` | `tp6.txt` : 0 échec | Savoir répondre aux questions à l'oral |
| **7. Kafka Streams** | PipeDemo, WordCountDemo, état, changelog, reprise, nettoyage | Oui | `tp7.txt` : 13 contrôles, 0 échec | Savoir expliquer changelog et repartition |
| **8. Keycloak** | Realm, trois rôles, quatre utilisateurs, matrice 200, 401, 403, 201, 201 ; protection de Booking | Oui, y compris « Pour aller plus loin » | `parcours-complet.txt`, sections TP8 | Aucun |
| **9. Angular et OAuth2** | Code et PKCE, bibliothèque OIDC, guards, rôles, erreurs, cloche SSE, renouvellement, déconnexion | Oui | `tp9-navigateur.txt` : 15 étapes, 0 échec ; captures ; tests Angular | Relecture par Manar et Salma |

## Ce que demande le TP9

L'application Angular doit utiliser Keycloak et la gateway :

1. connexion par redirection, avec le flux Authorization Code et PKCE ;
2. jeton ajouté automatiquement, mais seulement vers la gateway ;
3. pages protégées selon la connexion puis selon le rôle ;
4. messages clairs pour 400, 401, 403, 404 et 409 ;
5. cloche de notifications en temps réel ;
6. renouvellement silencieux et vraie déconnexion.

## Écarts assumés avec les PDF

| TP | Le PDF | Le projet | Raison |
| --- | --- | --- | --- |
| 1 | `/actuator/gateway/routes` ouvert | fermé, 401 sans jeton | des tests du groupe exigent qu'il reste privé, même pour un administrateur |
| 6 | deux listeners sur le port 9092 | 9092 pour Windows, 19092 pour Docker | la configuration du PDF ne démarre pas : « Each listener must have a different port » |
| 8 | mots de passe égaux aux noms | identique, dans un realm séparé | les comptes `demo-*` du groupe ne changent pas |
| 9 | adresses `/event-service/api/...` | `/api/...` | routes déjà choisies par le groupe |
| 9 | jeton ajouté par `authInterceptor()` seul | précédé d'un petit intercepteur qui ajoute l'adresse de la gateway | évite de réécrire toutes les pages du groupe |
| 9 | organisateur visible | visible dans l'espace organisateur seulement | le catalogue public ne révèle pas les comptes |
