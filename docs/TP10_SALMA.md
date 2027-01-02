# TP10 — Réservations et mémoire

Branche issue de main (9b58740). Le module ai-assistant-service expose les routes d’Arij. Le contrôle du JWT, le quota et la limite de longueur précèdent la lecture. La branche fonctionne seule pour la question sur les réservations et l’effacement. Les relances sur le catalogue nécessitent aussi le modèle de la PR #27 et les outils Event de Manar.

## Démonstration avec deux comptes de test

1. Avec un client ayant déjà une commande, appeler POST /api/assistant/chat via la Gateway avec son jeton et le corps `{"message":"Quelles sont mes réservations ?"}`. Comparer les références avec son espace client. L’outil myBookings appelle uniquement GET /api/bookings, avec le JWT issu du ToolContext. Le modèle ne reçoit ni le jeton ni la liste privée.
2. Changer de client et demander « Mes réservations ? ». Vérifier que la liste change. Le rôle ADMIN est refusé même si CUSTOMER est présent, car Booking expose une liste globale aux administrateurs. Sans jeton, attendre 401. « Paie ma réservation » ne doit produire aucune écriture.
3. Après intégration du modèle et des outils Event, demander des concerts, puis « Et les places pour le premier ? ». Vérifier la relance avec le même compte, puis son isolation avec un deuxième compte. Redémarrer le service avant 20 minutes et vérifier la persistance.
4. Appeler DELETE /api/assistant/conversation avec le premier jeton. Attendre 204. Vérifier que le premier compte a perdu son contexte et que le second a conservé le sien.

## Choix d’intégration

Le contrat ConversationStore est repris à l’identique de la PR #27 (0a5adc2). Spring sélectionne JdbcConversations par @Primary. H2 embarqué convient à une instance. Le fichier local est sous ~/.ticketflow et Compose reprise utilise le volume assistant-memory. BOOKING_SERVICE_URL désigne le service Booking, par défaut http://localhost:8083 hors Docker.

Chaque couple émetteur et sujet du JWT possède sa fenêtre de cinq tours (dix messages). Les seules données conversationnelles persistées sont les identifiants publics d’événements. Pas de texte, de réponse privée ni de jeton. Les références expirent après 20 minutes sans nouvelle mémorisation. Une purge tourne chaque minute et au démarrage. Un effacement invalide les réponses encore en cours. Si deux questions se chevauchent, seule la dernière lecture peut ajouter un tour.

Les demandes personnelles reconnues suivent une liste de formulations françaises et anglaises, dont « Mes réservations ? » et « Show my bookings ». Le résultat est limité aux dix premières commandes renvoyées par Booking. Les autres formulations restent soumises aux règles de l’assistant général.

## Tests sans fournisseur externe

```sh
bash mvnw -B -ntp -pl services/ai-assistant-service -am test
```

BookingToolsTest utilise un serveur HTTP local pour vérifier le chemin, le jeton, les résultats vides, les erreurs et les droits. JdbcConversationsTest rouvre une vraie base temporaire et vérifie la séparation des comptes et émetteurs, la fenêtre, la suppression, une réponse tardive et la purge. AssistantControllerTest vérifie notamment qu’un rôle fourni dans le JSON ne confère aucun accès.
