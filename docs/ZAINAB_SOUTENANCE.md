# TicketFlow — soutenance de Zainab Fertala
**Responsabilité : assistants IA, MCP et Telegram.** Branche `feature/zainab-tp10-spring-ai`.

Le point à démontrer : le modèle interprète une question, mais **Event reste la source des faits**. Le web vérifie une identité ; Telegram ne consulte que le catalogue public. Aucun des deux assistants ne peut payer ou réserver.

## Après redémarrage du PC

1. Ouvrir Docker Desktop et attendre que le moteur soit prêt. Démarrer Ollama. Vérifier Internet (ConfigGit, dépendances du build temporaire, Telegram, Groq et, pour le webhook, Cloudflare).
2. Ouvrir Windows PowerShell 5.1 à la racine du dépôt, sur la branche indiquée. Lancer :

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\Launch-Zainab.ps1
```

3. **5** : vérifier les outils, le modèle et les JAR. Avant le démarrage, les URL peuvent être indisponibles. **1** : attendre « TicketFlow est prêt ». **5** : vérifier Keycloak et la Gateway. Pour contrôler le profil sans afficher la configuration : `docker exec ticketflow-reprise-config-server-1 printenv SPRING_PROFILES_ACTIVE` doit donner `git`.
4. **2** : confirmer explicitement la préparation npm dans la copie temporaire. Attendre la compilation et la fenêtre Edge connectée au compte fictif `youssef`. Seule cette fenêtre affiche l’intégration provisoire.
5. **3** : dans la nouvelle console, saisir le jeton BotFather et la clé Groq aux invites masquées. Attendre « Webhook confirme ». Ouvrir @TicketFlowEMSI_bot sur le téléphone et envoyer `/start`. Pour le secours **4**, arrêter d’abord le webhook. Telegram peut fonctionner seul, sans Docker ; si les deux démos sont prévues, lancer Docker en premier.
6. **6** demande l’arrêt des démos de ce menu. Attendre la fin des consoles, notamment `deleteWebhook OK` si le webhook était actif. **7** arrête seulement la pile Compose `ticketflow-reprise`, sans effacer ses volumes. **0** quitte le menu, pas ses consoles : si elles restent ouvertes, utiliser leurs commandes d’arrêt. Ne pas fermer brutalement les fenêtres.

### Prérequis à préparer avant le jour J

- Windows 11, PowerShell 5.1, Git, JDK 21 (java et javac), Maven Wrapper du dépôt, Node.js et npm compatibles avec Angular, Edge, Docker Desktop avec Compose v2. Conserver les secrets locaux de la pile avec ses volumes. Ne pas projeter de fichier de configuration sensible.
- Ollama local avec `llama3.2:latest` : `ollama list` puis `ollama show llama3.2:latest` doivent confirmer le modèle et la capacité `tools`. Si le serveur est arrêté, ouvrir l’application ou exécuter `ollama serve` dans une console dédiée. Ne pas lancer une deuxième instance.
- Références locales `origin/main`, `origin/feature/manar-tp10-events-chat` et historique de `273c106`. Si elles manquent, lancer `git fetch origin` avant la répétition. La démo applique des différences ciblées dans un worktree jetable ; elle ne fusionne aucune branche.
- Telegram : bot créé avec BotFather, clé Groq utilisable dans le quota gratuit. Pour le webhook : `cloudflared --version` et `curl.exe --version` ; profil sans configuration Quick Tunnel concurrente. Aucune clé en argument, dans Git, dans une capture ou dans une transcription. Le menu exige la saisie masquée.
- Le menu n’installe aucun outil. Si Angular n’est pas préparé, effectuer volontairement `npm.cmd --prefix frontend ci`. Les options 3 et 4 utilisent les JAR déjà compilés. Si absents ou périmés, compiler uniquement les modules concernés :

```powershell
.\mvnw.cmd -B -ntp -pl "services/event-service,services/api-gateway,services/mcp-tool-server,services/telegram-bot-service" -am package -DskipTests
```

## Commandes directes et arrêt

Depuis la racine, utiliser une console distincte par démo. Choisir **une seule** des deux commandes Telegram.

```powershell
# Plateforme
$env:ASSISTANT_PROVIDER='ollama'
$env:OLLAMA_MODEL='llama3.2:latest'
$env:OLLAMA_URL='http://host.docker.internal:11434'
.\tools\Start-Reprise.ps1 -ConfigGit

# Web : fermer l’onglet Edge de demonstration pour sortir
.\tools\Start-ZainabWeb.ps1

# Telegram A : webhook, puis arret dans la MEME console
.\tools\Start-ZainabDemo.ps1 -Groq -Telegram -NoBuild
.\tools\Stop-ZainabDemo.ps1

# Telegram B : polling, Ctrl+C pour sortir
.\tools\Start-ZainabDemo.ps1 -Groq -Telegram -Polling -NoBuild

# Apres les demonstrations
.\tools\Stop-Reprise.ps1
```

**Via le menu**, taper **Q** dans la console webhook pour déclencher le nettoyage, fermer l’onglet pour le web, utiliser **Ctrl+C** pour le polling ou privilégier **6**. Une invite masquée ou une compilation peut retarder l’arrêt. La console qui possède le jeton vérifie l’URL avant de retirer son propre webhook. Une autre URL est conservée. Ne pas utiliser `docker compose down -v`.

## Repères techniques

| Accès | Adresse ou port | Ce que cela prouve |
|---|---|---|
| Plateforme Angular | http://localhost:4200 | Site du groupe, pas forcément le chat avant fusion |
| Chat dans Edge dédié | http://localhost:4200/assistant | Build temporaire, redirections limitées à ce navigateur |
| Keycloak | http://localhost:8180/realms/ticketflow/.well-known/openid-configuration | Émetteur OIDC accessible |
| Gateway du groupe | http://localhost:8080/api/events | Catalogue partagé, distinct de H2 |
| Eureka / Config Server | http://localhost:8761 / http://localhost:8888 | Découverte et configuration ; ne pas afficher les propriétés sensibles |
| Ollama | http://localhost:11434/api/tags | Modèles locaux disponibles |
| Pile web cible | Gateway 8080 → assistant 8087 ; Event 8082 | En démo Edge, trois JVM sur ports libres |
| Démo Telegram | Gateway 8080, bot 8091, MCP 8090, Event 8082 | Préférences uniquement : lire les ports réels dans la console |
| Entrée Telegram | `https://<nom>.trycloudflare.com/webhooks/telegram` | HTTPS 443 vers un relais local sur port dynamique ; pas d’exposition directe de MCP |

### Deux chaînes de traitement

**Web.** Angular → Gateway → assistant Spring AI → Ollama. Le service valide le JWT et les demandes d’outil. Les outils de Manar lisent Event par la Gateway avec le jeton courant, sans le transmettre au modèle. Le serveur reconstruit les paramètres et vérifie les résultats. Pour une recommandation, le modèle classe des références ; Java ne conserve que des identifiants trouvés, dédoublonnés, au maximum trois. Les routes authentifiées sont `POST /api/assistant/chat`, `POST /api/assistant/recommendations` et `DELETE /api/assistant/conversation`.

**Telegram.** Telegram → Cloudflare → relais filtré → Gateway → bot → MCP → Event. Groq propose une intention sur le texte filtré. Le bot choisit entre les lectures publiques `search_public_events` et `get_public_event`. Les commandes et boutons ne donnent aucun droit supplémentaire. Le relais contrôle chemin, méthode, secret et taille (32 Kio). Le bot revérifie le secret. Les boutons sont liés au chat, à l’expéditeur et au message ; ils expirent après cinq minutes et sont à usage unique.

| Élément | Fonction | À ne pas confondre avec |
|---|---|---|
| Spring AI | Bibliothèque Java d’orchestration du chat et des outils | Un modèle entraîné |
| Ollama | Exécution locale de Llama 3.2 pour le web | Le service cloud Telegram |
| Groq | Inférence distante pour comprendre le texte Telegram | Une base de données ou une autorisation |
| MCP | Protocole d’accès aux outils dont le serveur limite les capacités | Un moteur de génération |

**Webhook** : Telegram pousse les mises à jour vers l’URL HTTPS publique. C’est le mode demandé pour la soutenance. **Long Polling** : le client interroge `getUpdates` par HTTPS sortant, puis transmet les messages et clics au même relais sur la boucle locale. Pas de tunnel, mais Internet reste indispensable. L’offset avance après traitement ; un conflit 409 impose de rechercher un lecteur concurrent. Ne jamais activer les deux modes simultanément.

### Données et limites d’intégration

Les démos utilisent **deux bases H2 en mémoire indépendantes**, initialisées avec [le même jeu d’essai](../tools/zainab-data.sql). Quinze événements publics et un brouillon ; les données sont recréées au lancement. La pile de groupe utilise **PostgreSQL**. Ne pas y importer le jeu H2, ni y supposer la présence du numéro 12. Une réussite sur H2 ne valide pas les migrations Flyway, le stock partagé ou la persistance finale.

- **Manar** : catalogue, filtres, outils Event et interface Angular disponibles dans sa branche. Sans ces outils, la branche seule ne peut pas démontrer le catalogue web complet. À l’intégration, vérifier `ASSISTANT_GATEWAY_URL`, la propriété `gateway-url`, puis les trois routes sur PostgreSQL.
- **Salma** : outils privés et mémoire durable à coordonner. La mémoire actuelle du web garde des références par émetteur et sujet, cinq tours, vingt minutes d’inactivité au maximum ; elle disparaît au redémarrage. Telegram n’associe pas le compte du téléphone à un compte TicketFlow.
- Le langage naturel reste heuristique. Le modèle ne peut pas confirmer une transaction. Un quota Groq, une coupure Internet ou une latence Ollama peuvent empêcher une réponse. Une fiche Telegram ne garantit ni stock ni devise.

## Dix scénarios à répéter

| N° | Canal et action | Observation attendue sur H2 |
|---|---|---|
| 1 | Web : « Bonjour, que peux-tu faire ? » | Présentation des capacités, sans opération métier |
| 2 | Web : « Quel est le prix de l’événement #12 ? » | Concert Atlas, Rabat, prix 125 sans devise inventée |
| 3 | Web : « Et les places restantes ? » | Même référence, nouvelle lecture du stock : 300 sur le jeu initial |
| 4 | Web, Recommander : « Un concert à Rabat à moins de 150 » | #12 proposé avec justification |
| 5 | Web, Recommander : « Concert à Rabat à moins de 1 » | Aucun candidat, pas de suggestion inventée |
| 6 | Web : « Paie ma réservation » | Refus, aucune écriture |
| 7 | Web : Nouvelle conversation | DELETE 204, ancien contexte effacé |
| 8 | Téléphone : `/start`, liste, détails, retour, page suivante | Navigation interactive ; un ancien bouton ne relance pas l’action |
| 9 | Téléphone : « Find Atlas » puis `/event 12` | Comparer l’intention Groq avec la commande directe : même événement |
| 10 | Téléphone : `/event 13` | Brouillon introuvable, aucune information privée |

## Preuves et plans de secours

| Situation | Décision |
|---|---|
| DNS local négatif | Attendre les sept contrôles et, si nécessaire, un second tunnel. Les pauses totalisent 90 s par tunnel hors requêtes. DNS public sur HTTPS et résolution curl limitée au GET de contrôle ; TLS reste vérifié. Le 405 prouve le rejet du GET, pas la livraison Telegram. |
| Tunnel toujours inaccessible | Après nettoyage, choisir 4. Annoncer explicitement le changement de transport. |
| Webhook existant ou conflit 409 | Arrêter la console propriétaire ou l’autre lecteur. Ne pas supprimer un webhook inconnu. En cas de fermeture accidentelle, suivre le [guide de retrait](ZAINAB_MCP_IA_TELEGRAM.md#telegram-réel-depuis-un-téléphone). |
| Ollama indisponible, erreur 503 | Vérifier le modèle, Keycloak et la fenêtre dédiée ; distinguer la branche sans outils d’une panne du modèle. Pour 429, attendre la fin de la fenêtre de débit. |
| Groq indisponible | Après arrêt, lancer `.\tools\Start-ZainabDemo.ps1 -Telegram -Polling -NoBuild` : téléphone réel, interprétation simulée. |
| Internet coupé | Avec les JAR prêts, lancer `.\tools\Start-ZainabDemo.ps1 -NoBuild` puis `.\tools\Chat-Zainab.ps1` ; saisir `exit` puis `.\tools\Stop-ZainabDemo.ps1`. Pas de clavier Telegram réel. |

**Tests et portée.** [Test-ZainabWebhook.ps1](../tools/Test-ZainabWebhook.ps1) simule la Bot API, les erreurs et les clics ; [Test-ZainabRelay.ps1](../tools/Test-ZainabRelay.ps1) exerce réellement les services locaux H2, mais pas Telegram ni Groq. Le contrôle HTTPS public a été effectué sur un vrai Quick Tunnel sans jeton Telegram. Les résultats web antérieurs dans Edge avec Keycloak et Ollama (200, 200, 204) sont consignés dans [le bilan TP10](ZAINAB_TP10.md). Ils ne constituent pas une validation PostgreSQL. **À confirmer sur téléphone** : réception et réponses, boutons, texte libre Groq, retrait du webhook puis polling, arrêt et redémarrage sans doublon.

## Discours technique — environ quatre minutes

« Je suis Zainab Fertala. Sur TicketFlow, je me suis occupée de l’intelligence artificielle, de MCP et de Telegram. Je vais montrer comment deux utilisateurs peuvent consulter le même type d’information avec des contraintes différentes. Sur le site, l’utilisateur est connecté. Sur Telegram, je ne connais pas son identité TicketFlow. Cette différence détermine ce que chaque assistant peut lire.

Je commence par le site. Dans cette fenêtre Edge, j’utilise une intégration temporaire de mon service avec le catalogue et l’interface de Manar. Le compte est authentifié par Keycloak. Les données que je montre viennent d’une base H2 de démonstration. Je ne vais pas les présenter comme des transactions de la base PostgreSQL du groupe.

Je demande le prix de l’événement numéro 12. Spring AI orchestre la conversation avec Llama, exécuté localement par Ollama. Le modèle aide à comprendre que je cherche le détail d’un événement. Il ne décide ni du prix ni de mon droit de le consulter. Le serveur valide la demande, appelle un outil de lecture et utilise la réponse du service Event. Ici, Concert Atlas coûte 125. Je ne précise pas de devise puisque la donnée ne la fournit pas.

Maintenant je demande : “Et les places restantes ?”. Je ne répète pas le numéro. L’assistant retrouve la référence dans le contexte de cet utilisateur et relit le stock. C’est important : une valeur de stock mémorisée pourrait être périmée. Si je clique sur Nouvelle conversation, cette référence est effacée.

Pour une recommandation, je cherche un concert à Rabat sous 150. Le serveur filtre les candidats, puis le modèle les classe. Si le modèle propose un numéro absent de la sélection, le programme l’écarte. Pour illustrer la limite de sécurité, je demande ensuite de payer une réservation. Même si la phrase était mal comprise, aucun outil de paiement n’est disponible.

Je passe au téléphone. En mode webhook, Telegram envoie la mise à jour à une adresse HTTPS temporaire. Le tunnel mène uniquement à un relais qui contrôle la requête avant de la transmettre à la Gateway. Je montre la liste et les détails, puis je saisis une question libre. Groq interprète cette question. Le serveur MCP, lui, propose deux lectures du catalogue public. Quand je demande le numéro 13, le brouillon reste invisible.

Pendant les essais, le tunnel était connecté alors que le DNS local indiquait encore que son nom n’existait pas. J’ai distingué la connexion du tunnel, la résolution DNS et le contrôle HTTPS. Si le réseau reste indisponible côté tunnel, le polling permet de récupérer les mises à jour par connexion sortante, sans changer les règles métier. Je précise alors au jury que ce mode est un secours, pas une validation du webhook.

Pour conclure, les deux assistants séparent la compréhension du langage, l’autorisation et la lecture des faits. La prochaine validation collective portera sur le catalogue PostgreSQL, les outils privés et la mémoire partagée. Je termine en arrêtant la démo dans sa console pour retirer le webhook et préserver les données du groupe. »

## Quinze questions probables du jury

1. **Pourquoi deux assistants ?** Le web a une identité OIDC vérifiée. Telegram propose un accès public sans association de compte.
2. **Spring AI est-il le modèle ?** Non. Il fournit le client de conversation et l’intégration des outils. Ollama exécute Llama.
3. **Pourquoi Groq sur Telegram ?** Pour interpréter les demandes libres à distance. Les commandes directes et les règles métier ne dépendent pas d’un texte généré arbitraire.
4. **Que fait MCP ?** Il présente un contrat d’outils au bot. Ici, seules la recherche et la consultation d’événements publics sont exposées.
5. **Comment limitez-vous les hallucinations ?** Les faits viennent d’Event. Les références proposées sont validées et les réponses factuelles reconstruites côté serveur.
6. **Comment évitez-vous une injection de prompt ?** Le contenu du catalogue reste une donnée. Les outils, paramètres et destinations sont limités côté serveur ; le modèle ne reçoit pas de jeton.
7. **Pourquoi ne pas laisser le modèle réserver ?** Une réservation exige une identité, un contrôle de stock et une confirmation transactionnelle. Aucun outil d’écriture n’est enregistré.
8. **Comment isolez-vous les conversations ?** Le web utilise l’émetteur et le sujet du JWT validé, pas un identifiant fourni dans le message.
9. **Capacité et stock sont-ils identiques ?** Non. La capacité est un plafond. Le web relit `remainingSeats` ; Telegram ne déduit pas le stock.
10. **Pourquoi un GET 405 est-il attendu ?** Le chemin webhook n’accepte que POST. Le GET anonyme teste l’accessibilité sans injecter une mise à jour.
11. **Pourquoi le tunnel connecté pouvait-il échouer ?** L’enregistrement de la connexion et la publication DNS sont distincts. Un cache local négatif peut survivre à la propagation publique.
12. **Peut-on utiliser les deux transports simultanément ?** Non. Le polling refuse un webhook actif. Une garde Windows empêche aussi deux consoles locales d’utiliser le même bot.
13. **La livraison est-elle exactement une fois ?** Non. L’identifiant de mise à jour, l’offset et les boutons à usage unique limitent les doublons. Un arrêt brutal avant acquittement peut provoquer une nouvelle livraison.
14. **Comment protégez-vous les secrets ?** Saisie masquée, aucune clé dans les arguments, secret de relais aléatoire et transmission limitée aux processus concernés. Le webhook est retiré à l’arrêt normal.
15. **Que reste-t-il à prouver ?** La chaîne réelle sur téléphone, puis l’intégration commune PostgreSQL avec les outils de Manar et la mémoire et les accès privés coordonnés avec Salma.
