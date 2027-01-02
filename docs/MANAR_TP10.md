# Lot Manar – Catalogue, disponibilité, outils IA et chat

## 1. Catalogue / stock

La disponibilité est dérivée des retenues déjà gérées par Event Service :
`remainingSeats = max(0, capacity - SUM(quantity WHERE status = 'ACTIVE'))`.
Aucune nouvelle colonne de stock et aucun deuxième compteur. Une libération rend les places disponibles.
La valeur est indicative à l'instant de la lecture ; Booking doit toujours effectuer le blocage atomique avant de confirmer une réservation.

- GET `/api/events` et GET `/api/events/{id}` : ajout de `remainingSeats` à la réponse.
- Recherche cumulable : `keyword`, `venue`, `from` (ISO-8601, inclusif), `to` (ISO-8601, exclusif), `minPrice`, `maxPrice`, `categorie`, `page`, `size`. Catégories : CONCERT, CONFERENCE, FESTIVAL, SPECTACLE, SPORT, AUTRE.
- Exemple : `GET /api/events?venue=Rabat&categorie=CONCERT&minPrice=0&maxPrice=150&page=0&size=10`.
- Le catalogue reste public et expose uniquement les événements PUBLISHED. Les filtres invalides renvoient 400.
- Angular affiche les places restantes et désactive le bouton Réserver quand l'événement est complet.
- La migration Flyway V5 crée `event_audit` dans Event DB. Les actions CREATED, PUBLISHED et CLOSED sont enregistrées dans la même transaction que l'action, avec l'issuer, le subject JWT et la date. Les actions refusées ne laissent pas de fausse trace de succès.

Exemple de vérification SQL (connexion administrateur de Event DB ; aucune route publique pour le journal) :

```sql
SELECT event_id, action, actor_subject, occurred_at
FROM event_audit ORDER BY id DESC;
```

## 2. Outils Spring AI (étape 5)

`EventTools` fournit trois outils annotés `@Tool` : `search_events`, `get_event` et `get_remaining_seats`.
Ils ne font que lire la Gateway, avec le JWT de la requête courante, sans clé ou jeton dans le prompt. La description libre et l'identité de l'organisateur sont exclues des résultats ; les titres et lieux restent des données non fiables que le prompt ne doit jamais interpréter comme instructions.
Une panne ou une réponse sans stock retourne un statut d'erreur, pas un stock inventé. La recherche est limitée à dix résultats par page.

Contrat avec Zainab et Salma : dans leur implémentation de `AssistantService`, injecter le bean `EventTools` et enregistrer ses outils sur chaque requête au ChatClient, avec les autres outils de l'équipe. Exemple à intégrer au client déjà configuré (ne pas remplacer la mémoire ni le prompt) :

```java
chatClient.prompt()
    .user(message)
    .tools(eventTools)
    .toolContext(Map.of(EventTools.ACCESS_TOKEN, jwt.getTokenValue()))
    .call().content();
```

La même configuration doit être appliquée au parcours de recommandations. Ne jamais transmettre le JWT en tant que paramètre annoté, texte utilisateur ou variable du prompt.
La Gateway est configurable par `ASSISTANT_GATEWAY_URL` (localhost:8080 en local ; api-gateway:8080 dans Docker). Les anciens outils MCP du bot Telegram restent inchangés.

## 3. Chat Angular (étape 9)

Depuis le menu Assistant IA (utilisateur connecté avec rôle TicketFlow), la page `/assistant` appelle :
- POST `/api/assistant/chat` avec `{ "message": "..." }`
- POST `/api/assistant/recommendations` avec `{ "wish": "..." }`
- DELETE `/api/assistant/conversation` pour effacer côté serveur.

Les jetons sont gérés par les intercepteurs existants. Les messages sont affichés par interpolation Angular (pas de innerHTML), conservés dans la page uniquement, et réinitialisés à la demande. Une erreur garde la question disponible pour réessayer.
La mémoire persistante du modèle reste à la charge de Salma, et la réponse réelle nécessite le modèle, le prompt et le câblage des outils dans AssistantService (Zainab/équipe). Le service provisoire de la branche commune peut répondre 503 tant que ce travail n'est pas fusionné.

## 4. Validation (étape 10)

À la racine :
```powershell
.\mvnw.cmd -B -ntp -pl services/event-service,services/ai-assistant-service test
```
Sur Linux ou macOS :
```bash
./mvnw -B -ntp -pl services/event-service,services/ai-assistant-service test
cd frontend
npm ci
npm run build
npm test -- --watch=false
```

Démonstration après fusion des autres étapes :
1. Publier un événement de trois places, consulter le catalogue.
2. Réserver trois places, constater « Complet », puis libérer une retenue.
3. Combiner lieu, catégorie, prix et dates, vérifier la pagination.
4. Contrôler le journal après création, publication et clôture.
5. Se connecter, demander « Combien reste-t-il de places pour l'événement X ? », puis demander un événement par lieu et budget ; vérifier la réponse contre l'API.
6. Tester les erreurs 401, 429 et 503 et effacer la conversation. Tester un titre contenant une instruction malveillante : le modèle doit traiter le titre comme une donnée, pas comme une instruction.

## Résultats de validation du 1er janvier 2027

| Contrôle | Résultat |
| --- | --- |
| Event Service (H2, migrations V1 à V5) | 37 tests réussis, 0 échec |
| Assistant Service (modèle non appelé, outils via serveur HTTP de test) | 17 tests réussis, 0 échec |
| Angular (suite complète) | 21 tests réussis, 0 échec |
| `npm run build` | Production compilée, avertissements de dépendances existantes |

Total : 75 tests réussis. Les tests Java ont été exécutés avec Java 21 et Mockito chargé comme agent JVM pour l'environnement de test. La pile Docker, PostgreSQL réel et le modèle IA connecté n'ont pas été testés dans cet environnement ; faire la démonstration intégrée après la fusion des autres étapes du TP10.
