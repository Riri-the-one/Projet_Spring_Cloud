# TP10 : API et sécurité de l'assistant

Étapes 6 et 8 du TP10. Service `ai-assistant-service`, port 8087, joignable par la Gateway.

## API

Toutes les adresses commencent par `http://localhost:8080/api/assistant` et exigent un jeton.

| Appel | Corps | Réponse |
| --- | --- | --- |
| `POST /chat` | `{"message":"..."}` | `{"answer":"..."}` |
| `POST /recommendations` | `{"wish":"..."}` | `{"picks":[{"eventId":1,"title":"...","reason":"..."}]}` |
| `DELETE /conversation` | aucun | 204 |

| Code | Cause |
| --- | --- |
| 400 | Texte vide ou de plus de 500 caractères |
| 401 | Jeton absent, expiré ou invalide |
| 403 | Aucun rôle TicketFlow (refus de la Gateway) |
| 429 | Plus de 10 questions par minute pour cet utilisateur |
| 503 | Modèle indisponible. La cause est dans les journaux du service, pas dans la réponse |

Les erreurs 400, 429 et 503 du service sont en `application/problem+json` : Angular affiche `detail`.

## Brancher le modèle

Le [raccordement de Zainab](ZAINAB_TP10.md) conserve ces trois méthodes. Les lectures du catalogue nécessitent aussi les outils de Manar ; en leur absence, elles échouent en 503 :

- `chat(Jwt, String)`, `recommend(Jwt, String)` et `forget(Jwt)` ;
- en cas de panne du modèle, lever `AssistantUnavailableException(cause)`. Ne pas recréer la classe interne du TP : `ApiExceptionHandler` traite déjà celle-ci ;
- ne pas ajouter `ClockConfig` ni `Recommendations` : ils existent déjà.

## Sécurité : qui traite quel risque

| Risque | Parade | État |
| --- | --- | --- |
| Accès sans identité | Jeton vérifié par la Gateway puis par le service ; toute route non déclarée est refusée | Fait |
| Abus et coûts | 500 caractères, 10 questions par minute, réponse limitée à 1024 jetons | Fait |
| Identité falsifiée | Utilisateur lu dans le jeton, jamais dans le corps | Fait |
| Fuite dans les journaux | Ni jeton ni conversation ; refus 401, 403, 429 et 503 tracés | Fait |
| Fuite de la clé d'API | Variable d'environnement seulement | Fait |
| Fuite du jeton vers le modèle | `ToolContext` | Étape 5 |
| Actions non voulues, droits excessifs | Outils en lecture seule, avec le jeton de l'utilisateur | Étape 5 |
| Injection par une description d'événement | Description tronquée, règle du prompt | Étapes 3 et 5 |
| Réponse interprétée comme du code | Angular affiche du texte, jamais `innerHTML` | Étape 9 |

Limite connue : le compteur de questions est en mémoire. Avec deux instances du service, chacune compterait séparément.

## Tests

```powershell
.\mvnw.cmd -B -ntp -pl services/ai-assistant-service test
```

Ils n'appellent aucun modèle. L'exercice d'injection et la grille de questions (étape 10.4) demandent un vrai modèle et les outils.
