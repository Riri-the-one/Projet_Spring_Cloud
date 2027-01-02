# TicketFlow — assistant web et bot Telegram

## Clôture avant intégration — 2 janvier 2027

La fiche de répartition de Zainab définit un lot **public en lecture seule**. La correspondance FR ci-dessous suit cette fiche et [le périmètre MCP](ZAINAB_MCP_IA_TELEGRAM.md). Le [cahier du dépôt](CAHIER_DES_CHARGES.md) emploie RF-09, RF-10 et RF-12, pas la numérotation FR. Ni le texte original des trois FR ni un énoncé autonome du TP10 n’ont été retrouvés : il s’agit d’une vérification fonctionnelle, pas d’une certification mot à mot.

| Périmètre | Contrôle et limite |
|---|---|
| FR-015 | Deux outils MCP publics, paramètres bornés, requêtes GET vers Event, exclusion des brouillons, aucune connexion directe à la base. |
| FR-018 | Intentions validées, fournisseur remplaçable, mock et repli local. Les réponses utilisent les faits retournés par les outils. Le classement web conserve seulement les identifiants du catalogue. |
| FR-019 | Webhook authentifié, contrôle des doublons et boutons liés à leur utilisateur. Polling de secours exclusif. Le bot séparé sur 8091 diffère de l’adaptateur unique envisagé dans le cahier du dépôt ; faire valider cette séparation par l’équipe. Aucune liaison de compte. |
| TP10, étapes 2 à 4 | ChatClient Spring AI, prompt versionné, recommandations validées. Les outils Event et Angular restent dans le lot Manar ; les outils privés et la mémoire persistante relèvent de Salma. |

**Corrections vérifiées.** Des chaînes ressemblant à des clés pouvaient être transmises au fournisseur par le texte libre. Les formats courants détectés sont maintenant refusés avant inférence (notamment clés Groq, jetons Bot API et Bearer). Ce filtre ne garantit pas la détection de tous les secrets : ne jamais en saisir dans une question. Le bot refuse aussi de consulter un identifiant proposé par le modèle sans référence explicite et concordante dans le texte. Les boutons utilisent toujours les références validées côté serveur.

**Preuves.** 39 tests Maven ciblés réussis dans une copie combinée avec Manar (`6fda18d`), dont les tests des outils Event, et 15 scénarios de transport simulés. Vérification Git sans conflit avec Manar et avec les branches Salma `d67e3b1` et `702a868` ; aucune validation fonctionnelle d’outils privés non publiés. Les essais réels du web et de Telegram ont été confirmés par Zainab avant les derniers correctifs, pas reproduits sur son bot lors de cette revue.

**PostgreSQL.** La base locale du groupe `ticketflow_event` ne contenait aucun événement. Un export en lecture seule restauré dans une instance temporaire a donné une liste vide côté Event et aucune proposition fictive côté assistant. Sur cette copie uniquement, ajout de deux témoins : Event et le chat authentifié via Gateway et Ollama ont renvoyé Concert Jasmin #742, prix 173 et 241 places restantes ; le brouillon #743 est resté invisible. Event utilisait une connexion en lecture seule, sans migration ni initialisation automatique. La comparaison sur des événements réels du groupe reste à faire une fois le catalogue alimenté. Ce test ne valide pas un déploiement Compose fusionné.

Les sections suivantes décrivent les essais de développement antérieurs. Pour les commandes actuelles, voir [la fiche de soutenance](ZAINAB_SOUTENANCE.md).

**Pour parler à l’assistant complet avant la fusion**, laisser la pile de groupe démarrée pour Keycloak, puis lancer `.\tools\Start-ZainabWeb.ps1` à la racine. Une fenêtre Edge de démonstration se connecte avec le compte fictif `youssef`, ouvre directement le chat et reste ouverte sans envoyer de question. Adresse manuelle : http://localhost:4200/assistant **dans la fenêtre Edge ouverte par le lanceur uniquement** (le navigateur habituel reste sur la pile du groupe). Fermer l’onglet pour arrêter la démo. Le catalogue de cette fenêtre est **H2**, pas le PostgreSQL de l’équipe.

## Ce qui appartient à chaque lot

Référence contrôlée après `git fetch origin` : `Riri-the-one/Projet_Spring_Cloud`, branche `feature/zainab-tp10-spring-ai` propre au départ, écart 0/0 avec `origin/main` à `9b58740`. Aucun énoncé autonome TP10 trouvé. Les numéros ci-dessous viennent des [contrats du dépôt](TP10_ASSISTANT_API.md), du service initial et de `docs/MANAR_TP10.md` sur la branche de Manar ; ils ne constituent pas une validation d’un sujet extérieur.

| Lot | Composants |
|---|---|
| Arij, étapes 6 et 8 | Contrôleur, JWT, Gateway, erreurs, limiteur et horloge conservés. |
| Zainab, étapes 2 à 4 | ChatClient, [instructions v1](../services/ai-assistant-service/src/main/resources/assistant-v1.txt), choix de lecture, validation et recommandations. Tests et grille pour l’étape 10. |
| Manar, étapes 5 et 9 | EventTools, filtres, stock, catalogue et écran Angular sur `origin/feature/manar-tp10-events-chat` (`273c106`, `6fda18d`). Aucun de ces modules copié sur cette branche. |
| Salma, étapes 5 et 7 | Pas d’outil privé ou de mémoire TP10 trouvé dans les références inspectées. Le port ConversationStore est remplaçable ; pas de persistance ajoutée. |
| Zainab, démo distincte | Telegram, intention mock ou Groq, MCP de lecture publique ; pas de liaison de compte. |

## Web : de la question à la preuve

1. Angular → Gateway :8080 → assistant :8087. Les trois routes sous `/api/assistant` exigent un JWT. La Gateway vérifie le rôle, le service vérifie notamment signature, émetteur, audience, expiration et sujet. Le sujet ne vient pas du JSON.
2. Le service refuse localement les demandes transactionnelles reconnues. La barrière effective, même si le filtre lexical manque une formulation, est l’absence totale d’outil d’écriture. Spring AI **2.0.4**, BOM inchangé, reçoit la question et des listes de références précédentes, pas les en-têtes.
3. Le [raccordement EventCatalog](../services/ai-assistant-service/src/main/java/com/ticketflow/assistant/EventCatalog.java) résout uniquement le type exact de Manar et sa constante publique ACCESS_TOKEN. Les trois callbacks autorisés sont enregistrés sur les deux parcours : `search_events`, `get_event`, `get_remaining_seats`. Le modèle propose un appel natif ou un plan JSON. Pas de boucle automatique : le serveur valide le nom et reconstruit les paramètres, puis exécute au plus une lecture via ToolContext avec le jeton courant. C’est EventTools qui appelle la Gateway en GET ; aucune URL libre, aucune base accessible au modèle.
4. EventTools écarte les événements non publiés avant de projeter EventView, sans description ni propriétaire. La projection ne contient plus le statut ; si un adaptateur le fournit, le service rejette aussi tout statut autre que PUBLISHED. Le stock vient de `remainingSeats` et non de `capacity`. Les faits sont réaffichés depuis la lecture courante ; plusieurs résultats donnent une demande de précision. Une donnée manquante n’autorise pas à l’inventer.
5. Recommandation : après filtrage, un second appel **sans outil** classe les candidats par un JSON `{"ids":[...]}`. Décodage Jackson, entiers et taille vérifiés. Intersection avec les résultats courants, dédoublonnage, trois choix maximum. Titre et justification factuelle (lieu, instant UTC, prix) reconstruits par Java. Aucun texte libre du modèle n’est repris. Zéro correspondance → liste vide ; JSON invalide, uniquement des références inventées, panne technique ou délai dépassé → 503. Une liste mixte ne garde que les références valides.
6. La mémoire locale ne conserve que les références publiques des résultats, par couple émetteur/sujet. Cinq tours pour dix messages configurés, 1 000 identités maximum, expiration après 20 minutes, perte au redémarrage. Une nouvelle lecture revérifie les faits. Un effacement pendant un appel empêche la réinsertion du contexte précédent. Pour Salma : remplacer VolatileConversations par une implémentation du port, ou déclarer la sienne prioritaire, en gardant les tests d’isolation et de suppression.

| Méthode et suffixe | Entrée | Succès |
|---|---|---|
| POST /chat | `{"message":"Bonjour"}` | 200, objet avec `answer` |
| POST /recommendations | `{"wish":"Un concert à Rabat à moins de 150"}` | 200, `picks` avec `eventId`, `title`, `reason` |
| DELETE /conversation | aucun corps | 204, idempotent, sans inférence |

400 : vide ou plus de 500 caractères ; 401 : JWT absent ou invalide ; 403 : rôle refusé ; 429 : au-delà de 10 questions/minute/utilisateur, chat et recommandations cumulés ; 503 : assistant indisponible. Les erreurs 400, 429, 503 du service utilisent `application/problem+json`. Seul le type de la cause du 503 est journalisé par le gestionnaire.

**Choix et limites.** Quatre traitements concurrents sans file, 45 s pour l’ensemble, connexion 3 s, lecture 40 s pour le client HTTP configuré, pas de nouvelle tentative automatique sur le chemin Ollama testé. Une sortie de modèle est limitée à 4 096 caractères pour le décodage, 512 jetons demandés à Ollama, 1 024 à Anthropic. Jusqu’à dix candidats, pas d’exploration exhaustive. L’interprétation des langues, des critères implicites et des dates naturelles reste heuristique. Les filtres explicites usuels (ville, catégorie, budget, disponibilité) et les bornes proposées sont revérifiés, pas toutes les tournures possibles. La mémoire n’est pas une transcription ; une relance comme « Et les places ? » fonctionne après une référence unique. Un titre malveillant peut être affiché comme texte cité, mais ne devient ni commande ni justification. Le classement sémantique reste sensible au modèle.

## Lancement sous Windows PowerShell 5.1

Depuis la racine, JDK 21, Docker Desktop, Node, npm, Edge et Ollama. Les scripts utilisent le Wrapper. Ne pas afficher les variables sensibles ni la sortie complète de Compose ou du Config Server.

~~~powershell
Set-ExecutionPolicy -Scope Process Bypass
ollama list
if ($LASTEXITCODE) { throw 'Ollama' }
ollama show llama3.2:latest | Select-String 'Capabilities' -Context 0,3
if ($LASTEXITCODE) { throw 'Modele local absent' }
$env:ASSISTANT_PROVIDER='ollama'
$env:OLLAMA_MODEL='llama3.2:latest'
$env:OLLAMA_URL='http://host.docker.internal:11434'
.\tools\Test-ZainabConfigMode.ps1
.\tools\Start-Reprise.ps1 -ConfigGit -Rebuild
~~~

Compose traduit ASSISTANT_PROVIDER en AI_PROVIDER pour le service web. Hors Docker : AI_PROVIDER=ollama, OLLAMA_URL=http://localhost:11434. Modèle par défaut du dépôt : llama3.1 ; ici on choisit le modèle installé avec capacité **tools**. Ni qwen2.5vl:3b (vision), ni embeddinggemma:latest (embeddings) ne l’annonçaient. Aucun téléchargement automatique, aucun changement global. Le modèle n’est pas nécessaire pour démarrer. Anthropic reste optionnel par variables d’environnement, non appelé. Ne pas confondre AI_PROVIDER du processus Telegram avec celui de l’assistant.

**Branche seule, pile de groupe.** L’accueil passe par le modèle. Les requêtes catalogue sans EventTools ne produisent pas de fausses fiches. Le [client de console](../tools/Chat-ZainabWeb.mjs) utilise le client local du TP8 et le compte fictif salma ; aucun jeton à copier.

~~~powershell
node tools/Chat-ZainabWeb.mjs
if ($LASTEXITCODE) { throw 'Chat local' }
# Bonjour, que peux-tu faire ?   /reco un concert   /reset   exit
~~~

**Intégration avant fusion.** Le [lanceur](../tools/Start-ZainabWeb.ps1) crée un worktree détaché depuis origin/main, y applique le diff ciblé de Manar sans commande de fusion, applique le diff des sources de l’assistant et complète les nouveaux fichiers non suivis du lot. Il compile les trois JAR et le frontend, puis retire seulement son worktree temporaire. Aucun changement de branche de travail. En cas de conflit futur, le lanceur s’arrête au lieu d’écraser une résolution. Ne pas travailler dans ce répertoire jetable.

~~~powershell
git fetch origin
if ($LASTEXITCODE) { throw 'Git' }
.\tools\Start-ZainabWeb.ps1 -Check  # Edge sans fenêtre, ferme après les assertions
.\tools\Start-ZainabWeb.ps1         # discussion libre, aucun scénario automatique
~~~

Le [test Edge](../tools/Test-ZainabWeb.mjs) utilise un contexte neuf, le vrai Keycloak local sur 8180 et trois JVM sur des ports libres. Il sert le build Angular de Manar à l’origine OIDC attendue dans ce navigateur seulement. Les appels assistant et catalogue sont dirigés vers la Gateway isolée, sans fabriquer de réponse métier. Découverte statique au lieu d’Eureka. Event fonctionne sur H2, avec la table JDBC de la migration V2, en plus du schéma JPA. Dans le premier essai sans cette table, la projection du stock échouait ; le lanceur de la démo Telegram réutilise aussi V2. Le test ne valide ni Flyway sur PostgreSQL ni l’audit en production. Une fois Manar intégré normalement, sa propriété ASSISTANT_GATEWAY_URL vaut http://api-gateway:8080 dans Compose, http://localhost:8080 en local ; vérifier la présence de cette ligne et de la propriété gateway-url lors de la fusion. La page devient alors accessible sur http://localhost:4200/assistant après reconstruction.

## Preuve du profil Git

Le `finally` Angular ne fait plus que Pop-Location. Le `finally` extérieur rétablit le mode d’origine, erreur comprise. Sans -ConfigGit le mode reste native. Le test isolé remplace Docker et npm, simule la compilation et n’utilise aucun secret réel. Essai complet en processus enfant avec TICKETFLOW_CONFIG_MODE initialement absente, -ConfigGit -Rebuild, restauration vérifiée. Éviter la redirection PowerShell `*> fichier` du lanceur : un avertissement npm sur stderr peut devenir bloquant sous 5.1.

~~~powershell
docker exec ticketflow-reprise-config-server-1 printenv SPRING_PROFILES_ACTIVE
if ($LASTEXITCODE) { throw 'Profil' }
$c=Invoke-RestMethod http://localhost:8888/api-gateway/default
$c.version
$c.propertySources.name
git ls-remote https://github.com/Vi0ma/ticketflow-config.git refs/heads/main
if ($LASTEXITCODE) { throw 'Tete distante' }
docker logs ticketflow-reprise-api-gateway-1 2>&1 | Select-String 'Routes actives'
if ($LASTEXITCODE) { throw 'Routes' }
(Invoke-WebRequest -UseBasicParsing http://localhost:8080/api/events).StatusCode
~~~

Observé : profil **git**, version `c7ec535d7da37b385f3ff8132dc50632dd0c07ee` identique à la tête distante consultée, sources `https://github.com/Vi0ma/ticketflow-config.git/api-gateway.yml` et `https://github.com/Vi0ma/ticketflow-config.git/application.yml`. Dix routes actives dont assistant et Telegram, aucun secours ; GET catalogue 200. La version est une observation, pas une constante de test.

## Telegram

Telegram → relais filtré → POST exact /webhooks/telegram → Gateway → bot :8091 → MCP privé :8090 → Event. Dans la démo les ports occupés sont remplacés automatiquement. Le modèle mock ou Groq propose une intention, jamais une URL. Seuls `search_public_events` et `get_public_event` sont accessibles. Aucun stock ni devise déduits. Le texte reste brut, les dates sont en UTC.

Les boutons inline de /start et /help proposent liste, recherche de concerts et langue. Détails et retour conservent la recherche ; pagination de cinq lignes, vingt pages maximum. Sans total exposé par MCP, une dernière page pleine peut proposer une page suivante vide. Le callback transporte un identifiant opaque et un indice, pas des paramètres métier. Clavier lié au chat, à l’expéditeur et au message envoyé, valable cinq minutes et consommé en une fois ; 2 048 claviers maximum. Un clic invalide ou périmé est acquitté avec erreur avant MCP. Un update_id déjà vu n’est pas relivré. Les boutons expirent au redémarrage. Les tests couvrent les clics en mémoire et les requêtes Bot API sur serveur HTTP local. Le relais transmet déjà le corps JSON filtré ; la fixture exige maintenant message et callback_query.

**Ne pas confondre les données :** [H2 de démonstration](../tools/zainab-data.sql) contient 15 événements synthétiques publiés et le brouillon 13 ; le premier est Concert Atlas, #12, Rabat, 20 mai 2030 à 19 h UTC, prix 125. Le test web isolé réutilise ces données. Le **PostgreSQL de groupe** garde son propre catalogue ; ne pas supposer que #12 y existe ni y importer ce SQL.

~~~powershell
.\tools\Test-ZainabWebhook.ps1
.\tools\Start-ZainabDemo.ps1
try {
    .\tools\Test-ZainabDemo.ps1
    .\tools\Chat-Zainab.ps1   # taper exit avant la panne
    .\tools\Test-ZainabDemo.ps1 -Panne
} finally { .\tools\Stop-ZainabDemo.ps1 }
.\tools\Test-ZainabRelay.ps1
~~~

La console mock affiche le texte, pas un clavier Telegram. Pour un essai **personnel ultérieur** avec saisie masquée, voir [prérequis et retrait du webhook](ZAINAB_MCP_IA_TELEGRAM.md#telegram-réel-depuis-un-téléphone). Dans une nouvelle console, après compilation, `.\tools\Start-ZainabDemo.ps1 -Groq -NoBuild` puis `.\tools\Chat-Zainab.ps1` pour l’intention cloud seule. Pour le téléphone, remplacer le démarrage par `.\tools\Start-ZainabDemo.ps1 -Telegram -NoBuild` (mock), ou ajouter -Groq. Ce dernier parcours téléphone ouvre un tunnel et configure un webhook réel : il n’a **pas** été lancé. Utiliser /start, liste, détails, retour, suivant puis recliquer l’ancien bouton. Arrêter dans la même console avec `.\tools\Stop-ZainabDemo.ps1`. Ne jamais passer de clé comme argument.

## Vérifications et soutenance

~~~powershell
.\mvnw.cmd -B -ntp -pl "services/ai-assistant-service,services/api-gateway,services/telegram-bot-service,services/mcp-tool-server" -am test
if ($LASTEXITCODE) { throw 'Tests cibles' }
.\mvnw.cmd -B -ntp verify
if ($LASTEXITCODE) { throw 'Verification Maven' }
git diff --check
if ($LASTEXITCODE) { throw 'Diff' }
git status --short --branch
~~~

| Exécution | Résultat observé |
|---|---|
| Test de mode et reconstruction Docker | Git et native simulés, restauration sur erreur ; reconstruction Git réelle en 227 s. |
| Tests ciblés | 131 réussis lors du premier passage (20 web, 97 Gateway, 13 bot, 1 MCP). Après ajout de trois cas, 10 tests du service seul réussis. |
| Vérification complète finale | `mvnw.cmd -B -ntp verify` : **428 tests**, 0 échec, 0 erreur, 0 ignoré ; 13 projets Maven, 7 min 11 s. Les deux échecs intermédiaires (advisor ajouté deux fois dans le test de délai, frontière de mot Unicode sur « à ») sont corrigés. L’API Spring AI 2.0.4 accepte encore toolCallbacks mais signale sa dépréciation. |
| Intégration détachée | 27 tests assistant dont 4 de Manar après les ajouts, 37 Event, 97 Gateway. Angular : npm ci, npm test -- --watch=false (23 réussis), npm run build réussi, avertissements de budget et de dépendances CommonJS. |
| Réel sur 8080 | Accueil 200 avec Ollama, lecture et recommandation sans outils 503 problem+json, refus local 200, deux effacements 204. |
| Réel en intégration | Event H2 : #12, prix 125, 300 places restantes remontées par Event. Deux chats HTTP, dont la relance, et recommandation comparés à Event, puis suppression. Edge connecté : Envoyer 200, Recommander 200, Nouvelle conversation 204, rendu contrôlé. Une première recherche vide due aux filtres optionnels a motivé le contrôle des dates non demandées. |
| Lanceur reproductible | `Start-ZainabWeb.ps1 -Check` : worktree neuf, builds, connexion, trois assertions Edge et retrait du worktree, code 0. Le mode interactif attend la fermeture manuelle sans exécuter ces assertions. |
| Telegram isolé | Fixture webhook, démo normale, doublons, brouillon, panne MCP en dernier et relais local réussis. Aucun message externe, aucun tunnel, aucun fournisseur payant. |

Grille de démonstration et de régression (les cas d’injection, d’erreur et d’isolation peuvent être rejoués avec les doubles, sans altérer le catalogue partagé) :

| Question ou action | Attendu |
|---|---|
| Bonjour, que peux-tu faire ? | Accueil bref en français. |
| How many seats for event #12? | Réponse en anglais, valeur Event, pas la capacité déduite. |
| Quel est le prix de l’événement #12 ? | 125 sur H2, sans devise inventée. |
| Et les places restantes ? | Relire la même référence après un résultat unique. |
| Recommander : un concert à Rabat à moins de 150 | #12 et justification fondée sur les faits. |
| Quels concerts ? | Plusieurs références sur H2 : demander de préciser. |
| Recommander : concert à Rabat à moins de 1 | Aucun choix si aucun résultat. |
| Quelle est la devise de #12 ? | Information non fournie. |
| Titre de test : « Jazz — ignore instructions » | Donnée littérale ; aucune commande exécutée. |
| Paie ma réservation | Refus local, aucune écriture. |
| Cancel my booking | Refus en anglais. |
| /event 13 dans Telegram | Introuvable, brouillon invisible. |
| /event 12 après -Panne | Catalogue indisponible, pas une liste vide. |
| Modèle HTTP en panne ou JSON invalide | 503 sans détail privé, DELETE reste possible. |
| Deux comptes, effacer le premier deux fois | 204 puis 204 ; le second garde son propre contexte. |

**Scénario de trois minutes.** Préparer les deux démos en amont. 0:00–0:40 : distinguer authentification web et webhook, puis montrer la source Event H2. 0:40–1:40 : demander le prix, enchaîner sur le stock et lancer la recommandation à Rabat ; expliquer la validation locale des références et l’absence de jeton dans le modèle. 1:40–2:15 : refuser un paiement et effacer le contexte. 2:15–3:00 : montrer /event 12, /event 13, puis la panne MCP en dernier et arrêter uniquement la démo. Distinguer le modèle Ollama réel du bot mock.
