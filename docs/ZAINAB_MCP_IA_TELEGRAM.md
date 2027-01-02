# TicketFlow — catalogue public par Telegram

Lot Zainab FERTALA · FR-015 (MCP), FR-018 (assistant), FR-019 (bot), FR-021 (sécurité et exploitation). Périmètre : lecture du catalogue, sans compte client. Voir la [démo de trois minutes](ZAINAB_DEMO.md).

**TP10 :** l’assistant web sur 8087 est distinct de ce bot. Le webhook accepte maintenant aussi les `callback_query` pour la navigation inline. L’état éphémère du clavier n’est pas une mémoire de conversation. Voir [tests et limites des boutons](ZAINAB_TP10.md#telegram).

**Lancement après fusion.** Le [menu Windows](ZAINAB_SOUTENANCE.md) utilise par défaut le catalogue commun. En direct, ajouter `-CommonCatalog` à Start-ZainabDemo pour réutiliser Event sur 8082 sans lancer de JVM Event ni charger le SQL. Sans cette option, le script direct reste autonome sur H2. Les JVM de démo écoutent sur des ports dynamiques de boucle locale, affichés au démarrage. Le menu peut arrêter ses sessions avec 6. Les deux modes se testent sans réseau Telegram en omettant `-Telegram` et `-Groq`.

~~~mermaid
flowchart LR
  T[Telegram] -->|HTTPS| C[Cloudflare Quick Tunnel]
  C --> R[Relais local]
  R -->|POST /webhooks/telegram| G[Gateway locale]
  P[Script mock] --> G
  G -->|secret webhook| A[Telegram Bot Service]
  A <-->|intention JSON| L[Règles locales ou LLM]
  A <-->|Streamable HTTP /mcp + Bearer| M[MCP privé]
  M <-->|GET /api/events ou détail| E[Event commun ou H2]
  A -->|texte simple| S[sendMessage ou capture locale]
~~~

### Choix et contrats

Java 21, parent Boot 4.0.8, Cloud 2025.1.2, Wrapper Maven 3.9.16. Le SDK Java MCP officiel 0.17.2 fournit directement le servlet stateless et le client Streamable HTTP. Pas de BOM IA supplémentaire ni de session métier. Le client négocie la version avec initialize avant l’appel. Un client par lecture simplifie la reprise après panne au prix d’un aller-retour supplémentaire. Le test découvre les outils avec tools/list.

| Outil | Arguments de tools/call | Appel HTTP |
|---|---|---|
| search_public_events | {"keyword":"Atlas","venue":"Rabat","page":0,"size":5} | GET /api/events? page et size toujours fournis ; titre partiel et lieu exact, sans distinction de casse |
| get_public_event | {"id":12} | GET /api/events/12 |

Les deux chaînes sont facultatives, non blanches, maximum 80 caractères. Page 0–1000 (défaut 0), taille 1–10 (défaut 5). Détail : entier positif sur 64 bits. Les clés supplémentaires sont rejetées. Les outils renvoient un contenu texte JSON, par exemple :

~~~json
[{"id":12,"title":"Concert Atlas","venue":"Rabat","startsAt":"2030-05-20T19:00:00Z","price":125.0}]
~~~

La liste vide signifie aucun résultat ou détail non public (404 compris). Le serveur vérifie PUBLISHED, écarte description, capacité, catégorie et métadonnées, et ne relaie pas X-Total-Count. Pas de filtre ville, prix ou date, aucune devise ni disponibilité déduite. Connexion Event 1 s, réponse 3 s puis lecture bornée à 2 s et 128 Kio. Une erreur d’outil est distinguée d’une liste vide. Le modèle ne reçoit jamais le catalogue et ne choisit ni URL ni nom de fonction.

Le POST doit porter X-Telegram-Bot-Api-Secret-Token. Exemple synthétique (remplacer date par les secondes Unix courantes) :

~~~json
{"update_id":41,"message":{"date":1900000000,"chat":{"id":1},"text":"/event 12"}}
~~~

- Secret vérifié avant lecture. 403 si incorrect, 413 au-delà de 32 Kio, 400 pour JSON ou champs indispensables invalides. Les types non pris en charge et les messages de plus de 300 s ou de plus de 30 s dans le futur sont acquittés sans action. Un bouton périmé ne déclenche aucune lecture MCP. Texte absent, trop long (>400) ou commande inconnue : aide.
- Admission synchronisée par update_id, rétention 600 s, 10 000 entrées, 15 admissions/s globales, deux travailleurs et 32 places en attente. Saturation : 429 ou 503 sans mémoriser le refus. 200 signifie accepté ou déjà vu, pas livré. X-Correlation-Id relie l’admission au diagnostic d’échec sans identifiant utilisateur.
- sendMessage : texte brut limité à 4 000 caractères. Une reprise sur 5xx ou 429 si retry_after ≤15 s ; pas de reprise automatique après erreur réseau ambiguë. Un échec définitif est signalé sans contenu. Le registre et les travaux en attente sont perdus au redémarrage ; aucune garantie exactement une fois. Une seule instance pour la démo.
- En mode Telegram mock uniquement, le profil zainab-demo ajoute GET /capture sur l’assistant uniquement, avec le même secret et lecture destructive (64 réponses maximum). Aucune route Gateway pour cette file ou MCP. Hors démo, le mode mock ne conserve rien. Ne jamais activer ce profil en production.
- Seul le chemin POST exact est ouvert sans JWT. Les autres règles existantes restent inchangées. MCP rejette les requêtes avec Origin et exige un Bearer distinct. Seule la santé est exposée par Actuator sur les deux nouveaux modules. Ne pas activer les traces HTTP détaillées.

### Installation locale Windows

Depuis la racine, JDK 21 dans PATH et accès Maven Central pour le premier téléchargement. Ni Docker, ni PostgreSQL, ni Eureka, ni Keycloak requis. La Gateway charge directement les routes partagées et conserve sa chaîne de sécurité. Event utilise son vrai contrôleur, son dépôt JPA et H2 éphémère, pas les migrations PostgreSQL. Le [script de démarrage](../tools/Start-ZainabDemo.ps1) construit les JAR, génère deux secrets, sélectionne des ports libres et attend la disponibilité. Garder la même console.

~~~powershell
Set-ExecutionPolicy -Scope Process RemoteSigned
.\tools\Start-ZainabDemo.ps1
try {
    .\tools\Test-ZainabDemo.ps1 -Panne
} finally {
    .\tools\Stop-ZainabDemo.ps1
}
~~~

Après une compilation réussie, ajouter -NoBuild au démarrage pour réutiliser les JAR. Pour une lecture indépendante pendant la démo :

~~~powershell
Invoke-RestMethod "$($ZainabDemo.urls[0])/api/events/12"
~~~

Tests sans compte externe (vérifier $LASTEXITCODE après chaque commande native) :

~~~powershell
.\mvnw.cmd -B -ntp -pl services/mcp-tool-server -am clean verify
.\mvnw.cmd -B -ntp -pl services/telegram-bot-service -am clean verify
.\mvnw.cmd -B -ntp -pl services/api-gateway,services/event-service -am verify
.\mvnw.cmd -B -ntp verify
git diff --check
~~~

[CatalogTest](../services/mcp-tool-server/src/test/java/com/ticketflow/bot/CatalogTest.java) : client et serveur réels, Event HTTP contrôlé (erreurs, brouillon, délai, encodage). [BotTest](../services/telegram-bot-service/src/test/java/com/ticketflow/bot/BotTest.java) : modèle et Telegram HTTP locaux, règles, concurrence, reprise. [GatewaySecurityTest](../services/api-gateway/src/test/java/com/ticketflow/apigateway/GatewaySecurityTest.java) : backend HTTP de test, POST exact, refus GET, barre finale et MCP. La preuve avec Event réel est le [test PowerShell](../tools/Test-ZainabDemo.ps1).

### Configuration hors démo

[Exemple sans secrets](../infra/zainab.env.example). SERVER_PORT et SERVER_ADDRESS par processus ; 127.0.0.1 par défaut. EVENT_SERVICE_URL, MCP_SERVER_URL et TELEGRAM_BOT_URL sont des origines sans barre finale. Les deux nouveaux services sont autonomes. Le démarrage utilise le mock par défaut, même si des variables cloud existent. Seul -Groq active le modèle distant. Telegram reste simulé sauf si -Telegram est explicitement demandé.

~~~powershell
$env:MCP_SERVICE_TOKEN=[guid]::NewGuid().ToString('N')
$env:TELEGRAM_WEBHOOK_SECRET=[guid]::NewGuid().ToString('N')
$compose=@('-f','infra/docker-compose.yml','-f','infra/docker-compose.zainab.yml')
docker compose @compose config --quiet
if ($LASTEXITCODE) { throw 'Configuration Compose' }
docker compose @compose build mcp-tool-server telegram-bot-service
if ($LASTEXITCODE) { throw 'Construction Docker' }
~~~

L’extension s’utilise avec le socle du groupe déjà configuré, pas comme démo isolée. Vérifier d’abord la disponibilité de son Event sur 8082. Dans un environnement dédié où la recréation de Gateway et Event est prévue, utiliser `docker compose @compose up -d event-service mcp-tool-server telegram-bot-service api-gateway`. Le réseau interne catalogue relie Event, MCP et assistant. Aucun port ajouté sur l’hôte. L’assistant rejoint aussi le réseau par défaut pour la Gateway et les sorties HTTPS. Les images Java 21 tournent sous UID 10001 avec curl pour la santé. Ne pas régénérer les secrets entre deux services.

#### Variante Compose avec l'application complète

Cette variante n’est pas nécessaire avec le menu ou `-CommonCatalog`. Ne pas superposer les deux déploiements.

Après `tools/Start-Reprise.ps1`, dans la même console, avec deux secrets locaux distincts et l'assistant en mode mock :

~~~powershell
$env:MCP_SERVICE_TOKEN = [guid]::NewGuid().ToString('N')
$env:TELEGRAM_WEBHOOK_SECRET = [guid]::NewGuid().ToString('N')
docker compose --env-file infra/reprise/compose.env -f infra/docker-compose.reprise.yml -f infra/docker-compose.zainab.yml up -d --build event-service mcp-tool-server telegram-bot-service api-gateway
~~~

L'assistant lit alors le vrai catalogue PostgreSQL. Attendre environ une minute : Event et la Gateway sont recréés. De même, après un redémarrage d'Event seul, la Gateway répond 503 pendant environ 50 secondes, le temps qu'Eureka mette l'annuaire à jour. Pour arrêter l'assistant, dans la même console, avant `Stop-Reprise.ps1` : `docker compose --env-file infra/reprise/compose.env -f infra/docker-compose.reprise.yml -f infra/docker-compose.zainab.yml stop mcp-tool-server telegram-bot-service`.

### Chat PowerShell : mock ou Groq

Dans la même console depuis la racine, démarrer une seule démo à la fois. Le premier lancement compile et teste les services. Après compilation, ajouter -NoBuild. Pour rester hors ligne, retirer -Groq.

~~~powershell
Set-ExecutionPolicy -Scope Process RemoteSigned
.\tools\Start-ZainabDemo.ps1 -Groq
try { .\tools\Chat-Zainab.ps1 }
finally { .\tools\Stop-ZainabDemo.ps1 }
~~~

Le [lanceur](../tools/Start-ZainabDemo.ps1) utilise LLM_API_KEY si elle existe, sinon il demande une saisie masquée. Il retire temporairement la variable de l’environnement hérité par Maven et les autres JVM, puis restaure l’état initial de la console. Seul le processus assistant reçoit la clé à son démarrage. Ne pas taper la clé comme question ou comme argument. Aucune inscription ni modification de forfait. Les requêtes naturelles consomment le quota du compte utilisé.

Le [chat](../tools/Chat-Zainab.ps1) envoie chaque question en UTF-8 par la Gateway avec un identifiant aléatoire sur 63 bits, puis lit uniquement la réponse correspondante via GET /capture?update=… sur la boucle locale. Taper **exit** pour quitter. Pas de mémoire entre questions. L’en-tête local X-AI-Source indique l’origine de l’interprétation, pas celle des faits :

| Indicateur | Interprétation |
|---|---|
| [groq] | Réponse structurée de Groq reçue et validée. Une panne MCP reste possible ensuite. |
| [mock] | Mode local, commande explicite ou protection locale ; aucun appel cloud. |
| [fallback-401] | Vérifier la clé et redémarrer. |
| [fallback-429] | Quota ou débit limité ; attendre avant de réessayer. |
| [fallback-500] ou autre statut | Échec HTTP du fournisseur. |
| [fallback-timeout] ou [fallback] | Délai dépassé, erreur réseau ou intention invalide. |

Aucune relance cloud automatique : après une erreur, les règles locales réinterprètent uniquement la question d’origine. Si elles ne comprennent pas, l’assistant affiche l’aide. Une réponse correcte en fallback ne prouve pas la connexion au modèle. Pour vérifier réellement Groq, poser une question naturelle et contrôler **[groq]**, pas une commande /event.

[Compatibilité OpenAI de Groq](https://console.groq.com/docs/openai) et [sorties structurées strictes](https://console.groq.com/docs/structured-outputs) : POST /openai/v1/chat/completions, sans streaming ni outils fournis au modèle. Le modèle openai/gpt-oss-120b reçoit un schéma JSON avec quatre propriétés obligatoires et aucune propriété supplémentaire. Exemple pour « Où se déroule le Concert Atlas ? » :

~~~json
{"kind":"keyword","value":"Concert Atlas","focus":"place","language":"fr"}
~~~

kind : keyword, venue, id, list, refuse ou clarify. value : texte borné, identifiant décimal positif ou chaîne vide pour les trois derniers cas. focus : overview, place, date ou price. language : fr ou en. Validation locale avant MCP ; une intention refusée ou ambiguë n’appelle aucun outil. Dates naturelles en UTC, commandes historiques en ISO. Les résultats restent locaux. Le [test de contrat](../services/telegram-bot-service/src/test/java/com/ticketflow/bot/GroqTest.java) utilise un serveur HTTP sur 127.0.0.1, pas le compte Groq.

### Telegram réel depuis un téléphone

**Secours sans tunnel** : depuis la racine, lancer `.\tools\Start-ZainabDemo.ps1 -Groq -Telegram -Polling -NoBuild` après compilation. Aucun besoin de cloudflared dans ce mode. Le bot doit être sans webhook actif et sans autre lecteur. Les messages et clics passent par le même relais local authentifié. Garder la console ouverte et arrêter avec Q (Ctrl+C en secours). Le webhook HTTPS reste le mode par défaut pour la soutenance.

Le bot doit avoir été créé avec @BotFather. Conserver le jeton dans un gestionnaire de secrets. Aucune clé dans un fichier, dans les arguments ou dans une conversation. Installer le client Windows une seule fois avec WinGet, puis **rouvrir PowerShell** pour recharger le PATH :

~~~powershell
winget install --id Cloudflare.cloudflared --exact
~~~

Depuis la racine du projet, dans une seule console Windows PowerShell :

~~~powershell
cloudflared --version
Set-ExecutionPolicy -Scope Process RemoteSigned
.\tools\Start-ZainabDemo.ps1 -Groq -Telegram
~~~

1. Le lanceur demande le jeton BotFather en saisie masquée et vérifie le nom du bot avec getMe. Saisir ensuite la clé Groq si elle n’existe pas dans LLM_API_KEY. Seul l’assistant reçoit ces deux valeurs parmi les processus lancés. Le script Telegram utilise aussi le jeton pour gérer le webhook. La console conserve un SecureString jusqu’à l’arrêt ; ne pas afficher son état interne.
2. Le lanceur compile, teste puis attend les quatre services. Après une compilation à jour, ajouter **-NoBuild**. Sans -Groq, Telegram reste réel mais la compréhension est locale. Sans -Telegram, aucun appel Bot API ni tunnel : utiliser le chat PowerShell.
3. Le [relais Java 21](../tools/TelegramRelay.java) écoute uniquement sur 127.0.0.1 et un port attribué par Windows. Le [script de transport](../tools/Zainab-Transport.ps1) dirige le Quick Tunnel **vers ce port uniquement**, jamais vers 8080. Il lit le sous-domaine temporaire trycloudflare.com et attend la connexion. Pas de domaine personnalisé ni d’abonnement Cloudflare requis. Le HTTPS se termine chez Cloudflare, qui transporte donc les mises à jour. Les sauts locaux passent par la boucle locale.
4. Avant enregistrement, le GET HTTPS anonyme sans redirection doit retourner 405. Si Windows ne résout pas le nom, le script consulte Google puis Cloudflare en DNS sur HTTPS et utilise curl.exe avec la résolution limitée à cette requête, certificat vérifié. Sept contrôles par tunnel (pauses de 4, 8, 12, 16, 20 et 30 s), une seule recréation en cas d’indisponibilité. Le script vérifie getWebhookInfo avant chaque écriture et ne remplace pas un webhook existant. Test local : `.\tools\Test-ZainabWebhook.ps1`.

   Le relais refuse les variantes du chemin, les paramètres de requête, les méthodes autres que POST et les corps non JSON ou de plus de 32 Kio. Il vérifie le secret aléatoire de session puis transmet le corps et le seul en-tête secret à la route fixe de la Gateway. L’assistant contrôle de nouveau le secret. Aucun contenu de réponse interne n’est renvoyé. /capture est désactivé en live. Ne pas utiliser les scripts de chat ou d’injection mock sur une session live.
5. Le [client Bot API](../tools/Telegram-Zainab.ps1) vérifie que le bot n’a pas de webhook existant, appelle setWebhook avec secret_token, puis compare getWebhookInfo à l’URL exacte. Attendre **Webhook confirme**, ouvrir le lien du bot sur le téléphone, puis envoyer /start et /search concert. Le bot est public : tout utilisateur connaissant son nom peut consommer le quota Groq. Garder la démo courte et les questions publiques. Seul le texte filtré est soumis au modèle, pas le profil ni les identifiants Telegram.
6. Dans la **même console**, avant de la fermer :

~~~powershell
.\tools\Stop-ZainabDemo.ps1
~~~

L’arrêt vérifie l’URL courante avant deleteWebhook et contrôle ensuite le retrait. Il conserve un webhook remplacé par ailleurs. Ne pas reconfigurer le bot simultanément : Telegram ne propose pas de suppression conditionnelle atomique. Même si le réseau tombe, le script tente d’arrêter le tunnel, le relais et ses quatre JVM et libère l’état de session. Les variables préexistantes de la console sont préservées.

**Dépannage.** Un Quick Tunnel est temporaire et sans garantie de disponibilité. Utiliser un profil sans config.yml/config.yaml sous .cloudflared, vérifier le PATH et l’accès réseau. Après une déconnexion, arrêter puis relancer pour obtenir une nouvelle URL. En cas de fermeture brutale de la console, les objets processus ne sont plus disponibles et le webhook peut rester enregistré. Ne jamais supprimer à l’aveugle celui d’une autre session. Pour vérifier manuellement après un incident :

~~~powershell
$bot = Read-Host 'Jeton BotFather' -AsSecureString
try {
    .\tools\Telegram-Zainab.ps1 getWebhookInfo -BotToken $bot
    # Seulement si cette URL est bien celle de votre ancienne demo :
    # .\tools\Telegram-Zainab.ps1 deleteWebhook -BotToken $bot
} finally { $bot.Dispose() }
~~~

**Test sans Internet après compilation** : dans une console sans démo active, lancer `.\tools\Test-ZainabRelay.ps1`. Les quatre services et le relais sont réels. Il n’y a ni tunnel, ni appel Telegram, ni Groq. Le test vérifie les refus HTTP, le rejeu, la réponse capturée et la panne MCP, puis nettoie la session. Le test JUnit de sendMessage utilise un serveur HTTP local. Une confirmation getWebhookInfo seule ne démontre pas la livraison : la preuve finale est la réponse reçue sur le téléphone.

Sources : [Quick Tunnels](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/), [client cloudflared](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/downloads/), [Telegram getMe](https://core.telegram.org/bots/api#getme), [setWebhook](https://core.telegram.org/bots/api#setwebhook), [getWebhookInfo](https://core.telegram.org/bots/api#getwebhookinfo), [deleteWebhook](https://core.telegram.org/bots/api#deletewebhook).

### Configuration optionnelle hors lanceur

Saisir les secrets sans littéral dans l’historique. Les variables du processus restent accessibles à son utilisateur ; fermer la console dédiée après usage. Ne pas versionner les valeurs ni partager la sortie de config sans --quiet.

~~~powershell
function Read-ZainabSecret([string]$label) {
    $value=Read-Host $label -AsSecureString
    [Net.NetworkCredential]::new('', $value).Password
}
$env:AI_PROVIDER='openai'
$env:LLM_BASE_URL='https://api.groq.com/openai/v1'
$env:LLM_MODEL='openai/gpt-oss-120b'
$env:LLM_API_KEY=Read-ZainabSecret 'Cle API'
~~~

Le fournisseur reçoit uniquement le texte de la demande naturelle filtrée, sans métadonnées Telegram. Le filtrage lexical n’est pas une anonymisation garantie : réserver le cloud à des demandes publiques et ne pas saisir de données sensibles. Les commandes restent locales. Pour les autres hôtes OpenAI compatibles, POST /chat/completions doit répondre par un objet JSON à une clé : id, keyword ou venue ; {} demande une précision. Proposition hors contrat : repli local, jamais d’exécution arbitraire. Panne ou JSON illisible : retour aux règles FR/EN. Exemple : « Cherche Atlas » ou « Find Atlas ». Coûts éventuels du fournisseur. Revenir à AI_PROVIDER=mock pour le désactiver.

Pour Telegram, ouvrir le compte officiel @BotFather, envoyer /newbot, choisir nom et identifiant et conserver le jeton dans un gestionnaire de secrets. Préparer un reverse proxy TLS qui ne transmet que POST /webhooks/telegram à la Gateway, sans journaliser les en-têtes. Garder le même secret webhook que dans l’assistant.

~~~powershell
$env:TELEGRAM_MODE='live'
$env:TELEGRAM_BOT_TOKEN=Read-ZainabSecret 'Jeton BotFather'
$env:TELEGRAM_WEBHOOK_URL='https://votre-domaine.example/webhooks/telegram'
# Recréer l’assistant avec ces variables avant inscription :
docker compose @compose up -d --no-deps telegram-bot-service
if ($LASTEXITCODE) { throw 'Assistant' }
.\tools\Telegram-Zainab.ps1 setWebhook
.\tools\Telegram-Zainab.ps1 getWebhookInfo
# Pour retirer le webhook uniquement :
.\tools\Telegram-Zainab.ps1 deleteWebhook
~~~

### Dépannage et limites

- Échec au démarrage : lire `target/demo-<session>.log` du module indiqué, vérifier Java 21 et les ports affichés. Après -Panne, arrêter puis redémarrer. Ne pas fermer la console avant Stop.
- 403 : comparer les sources de configuration du secret sans l’afficher. Catalogue indisponible : vérifier Event directement, puis la santé MCP, son URL et le Bearer partagé. Docker Desktop arrêté : utiliser la procédure Maven.
- P2 hors lot : persistance distribuée de l’idempotence, file durable et suivi de livraison. Aucune liaison de compte, réservation, annulation, paiement ou mémoire conversationnelle.

Références : [SDK MCP 0.17.2](https://github.com/modelcontextprotocol/java-sdk/tree/v0.17.2), [transport MCP](https://modelcontextprotocol.io/specification/2025-06-18/basic/transports), [Spring Boot 4.0](https://docs.spring.io/spring-boot/4.0/), [Spring Cloud](https://spring.io/projects/spring-cloud), [Telegram Bot API](https://core.telegram.org/bots/api#setwebhook), [Chat Completions](https://platform.openai.com/docs/api-reference/chat/create).
