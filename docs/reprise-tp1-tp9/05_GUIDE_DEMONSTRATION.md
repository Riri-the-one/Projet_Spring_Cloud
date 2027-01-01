# 05. Guide de démonstration

Suivre d'abord le [guide de lancement](GUIDE_LANCEMENT.md). Chaque partie se présente seule. Lancer `node tools/preparer-demo.mjs` juste avant pour avoir un catalogue propre.

## Application complète (environ 6 minutes)

Utiliser deux fenêtres : une normale pour karim, une privée pour salma. Mot de passe = nom du compte.

| Étape | Action | Ce qu'il faut dire |
| --- | --- | --- |
| 1 | Ouvrir http://localhost:4200 sans se connecter | Le catalogue est public : aucun jeton n'est envoyé. |
| 2 | Aller sur http://localhost:4200/organizer | `authGuard` envoie vers Keycloak ; Angular ne voit jamais le mot de passe. |
| 3 | Se connecter avec **karim**, saisir une date passée | Le message vient du serveur : il ne fait pas confiance au navigateur. |
| 4 | Créer puis publier un événement | Karim a le rôle ORGANIZER. |
| 5 | Fenêtre privée : se connecter avec **salma**, ouvrir `/organizer` | `roleGuard` affiche « Accès refusé ». Le backend renverrait aussi 403. |
| 6 | Réserver, puis « Simuler un paiement réussi » | Payment publie un événement Kafka ; Booking confirme, Ticket crée les billets, Notification prévient. |
| 7 | Montrer la cloche | Elle s'allume sans recharger : c'est un flux SSE. |
| 8 | Ouvrir « Mes billets » | Un billet par place, avec QR code. |
| 9 | Fenêtre de karim : « Actualiser » les réservations reçues | L'organisateur ne voit que ses événements. |
| 10 | Se connecter avec **amina** | L'administratrice voit tout, avec le nom de l'organisateur. |
| 11 | Fenêtre privée : « Créer un compte », puis réserver | Keycloak crée le compte avec le rôle CUSTOMER par défaut. Personne ne peut se donner ORGANIZER ou ADMIN. |
| 12 | « Mon profil » : se désabonner, puis annuler une réservation | Notification lit la préférence avant l'envoi. Les confirmations restent envoyées. |

## Une démonstration par TP

| TP | Commande ou page | Résultat à montrer |
| --- | --- | --- |
| 1 | `curl.exe -i http://localhost:8080/api/events` | `200` et l'en-tête `X-Served-By: api-gateway` |
| 2 | http://localhost:8761 | sept applications `UP` |
| 3 | `.\tools\Test-Reprise-Tp3.ps1` | le message passe de v1 à v2 sans redémarrage |
| 4 | créer une réservation dans l'application | Booking lit l'événement avec Feign, par son nom Eureka |
| 5 | `node tools/test-reprise.mjs --panne` | 503, puis refus rapides, puis reprise |
| 6 | `.\tp\tp6-tp7-kafka\Test-Tp6.ps1` | partitions, groupes, retard, rejeu |
| 7 | `.\tp\tp6-tp7-kafka\Test-Tp7.ps1` | PipeDemo et WordCountDemo, état restauré |
| 8 | `node tools/test-reprise.mjs` | section « TP8 » : 200, 401, 403, 201, 201 |
| 9 | parcours ci-dessus | connexion, rôles, cloche |

## Questions probables

- **Pourquoi deux protections, guard et backend ?** Le guard améliore l'affichage ; un utilisateur peut le contourner. Seul le backend protège les données.
- **Pourquoi l'Outbox ?** La réservation et le message sont enregistrés dans la même transaction. Si Kafka est arrêté, le message part plus tard.
- **Que se passe-t-il si Kafka livre deux fois le même message ?** Rien en double : l'identifiant de l'événement est déjà enregistré.
- **Pourquoi 503 et pas 500 quand Event est arrêté ?** La panne est connue et temporaire. Le circuit évite d'attendre un service déjà en panne.
- **Pourquoi `fetchEventSource` et pas `EventSource` ?** `EventSource` ne permet pas d'envoyer l'en-tête `Authorization`.
- **Un jeton volé reste-t-il valable après la déconnexion ?** Oui, jusqu'à son expiration, au maximum 5 minutes : les services vérifient la signature sans interroger Keycloak.

## Observer le renouvellement du jeton (TP9)

1. Ouvrir http://localhost:8180, compte de console `admin` / `admin`, realm `ticketflow`.
2. Realm settings, Tokens : mettre « Access Token Lifespan » à 1 minute, puis Save.
3. Se reconnecter dans l'application, ouvrir l'onglet Network et attendre environ 30 secondes.
4. Un appel `/token` apparaît avec `grant_type=refresh_token`.
5. **Remettre 5 minutes.**
