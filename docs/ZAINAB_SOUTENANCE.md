# TicketFlow — soutenance de Zainab Fertala

**Assistants IA, MCP et Telegram** · version intégrée après les PR #27 à #31, branche `fix/zainab-assistant-final`. [Architecture, cinq corrections et résultats](ZAINAB_TP10.md) · [Détails Telegram](ZAINAB_MCP_IA_TELEGRAM.md).

## Après redémarrage du PC

1. Démarrer Docker Desktop (attendre « Engine running ») et Ollama. Ouvrir **Windows PowerShell 5.1** à la racine. Prévoir Java/JDK 21, Node et npm, Edge, Internet pour ConfigGit et les premières dépendances. Cloudflared est nécessaire seulement au webhook. Ne pas lancer simultanément une autre pile utilisant les ports du groupe.
2. Vérifier le projet et le modèle :

~~~powershell
Set-Location "$HOME\Desktop\Projet_Spring_Cloud"
Set-ExecutionPolicy Bypass -Scope Process
git status -sb
java -version
docker info --format '{{.ServerVersion}}'
ollama list
.\tools\Launch-Zainab.ps1
~~~

Si le modèle manque : `ollama pull llama3.2:latest`. Si l’API locale n’est pas déjà active, lancer `ollama serve` dans une autre console. L’API locale est sur 11434 ; ne pas la publier sur Internet.

3. **Menu 5** : vérifier les prérequis. **1** reconstruit les JAR et Angular puis démarre la plateforme en ConfigGit. Attendre le message de disponibilité. Si la plateforme fusionnée est déjà à jour et démarrée, passer directement à **2**. Ne jamais changer de branche ni appliquer de patch temporaire pour la démo.
4. **2** ouvre une fenêtre Edge connectée au compte pédagogique youssef sur http://localhost:4200/assistant. Le premier lancement installe Playwright Core dans tools/e2e si absent. Il s’agit du véritable site Angular ; on peut aussi s’y connecter manuellement avec un autre compte. Comparer les données à http://localhost:8080/api/events et vérifier Eureka sur http://localhost:8761.
5. En gardant le site ouvert, **3** lance Telegram avec Groq + webhook HTTPS, ou **4** Groq + Long Polling. Les deux utilisent l’Event commun. Saisir personnellement les secrets dans la console masquée. Ne jamais les coller dans une commande, une capture ou le chat. Ne pas ouvrir les deux transports en même temps.
6. **Q** dans la console concernée ou **6** dans le menu demande l’arrêt des démos de ce menu. En mode web, fermer l’onglet fonctionne aussi. Le polling termine la lecture en cours. Pour le webhook, attendre le retrait confirmé avant de quitter. **7** arrête les conteneurs sans supprimer les volumes ; **0** quitte le menu sans fermer les consoles autonomes.

### Bases et précautions

Le projet Docker s’appelle `ticketflow-reprise`. Conserver les volumes **et** le dossier ignoré `infra/reprise/.local` ; ne jamais le versionner. La PR #29 introduit la baseline Booking 0 puis V1 et le remboursement Payment V3. Avant le premier passage, vérifier la compatibilité des tables avec [les notes de Salma](SALMA_PR24.md). Sur volume existant le lanceur démarre PostgreSQL seul avant le démarrage métier, produit deux archives datées dans ce dossier et les relit entièrement avec pg_restore. Une erreur interrompt la suite. Cela ne remplace pas un essai de restauration sur copie ; si la structure est inconnue, rester sur une copie. Aucun script de ce guide ne réinitialise les données.

Le catalogue peut être vide. Dans ce cas demander à l’équipe des événements publiés avec dates adaptées pour la soutenance, ou annoncer explicitement le secours H2. Ne pas injecter de données de test dans la base commune. Pour « mes réservations », utiliser un compte CUSTOMER avec profil Customer existant ; une erreur HTTP n’est pas une liste vide.

## Commandes directes et arrêt

### Plateforme et web

~~~powershell
$env:ASSISTANT_PROVIDER='ollama'
$env:OLLAMA_MODEL='llama3.2:latest'
$env:OLLAMA_URL='http://host.docker.internal:11434'
$env:ASSISTANT_ZONE='Africa/Casablanca'
.\tools\Start-Reprise.ps1 -ConfigGit -Rebuild
.\tools\Start-ZainabWeb.ps1
~~~

Sans `-ConfigGit`, Config Server utilise le profil local native. Après reconstruction initiale, un simple `.\tools\Start-Reprise.ps1 -ConfigGit` réutilise les JAR. Dans Docker, `ASSISTANT_GATEWAY_URL=http://api-gateway:8080`, Booking sur `http://booking-service:8083`, mémoire H2 JDBC sur volume. Sur l’hôte hors Docker, utiliser localhost pour la Gateway et Ollama. Pour le client console : `node tools/Chat-ZainabWeb.mjs` (compte pédagogique salma, `/reco`, `/reset`, `exit`).

### Deuxième console, pendant que la plateforme fonctionne

~~~powershell
Set-Location "$HOME\Desktop\Projet_Spring_Cloud"
Set-ExecutionPolicy Bypass -Scope Process
# A : webhook HTTPS, avec cloudflared
.\tools\Start-ZainabDemo.ps1 -CommonCatalog -Groq -Telegram -NoBuild
# Fin du webhook manuel, dans cette même console
.\tools\Stop-ZainabDemo.ps1
# OU B : Long Polling, sans tunnel ni webhook actif ; Q pour sortir
.\tools\Start-ZainabDemo.ps1 -CommonCatalog -Groq -Telegram -Polling -NoBuild
~~~

Les commandes A et B sont des alternatives. Ne pas coller tout le bloc : attendre la fin de l’essai personnel avant l’arrêt. En direct, le webhook rend la main ; **Q pour le webhook est géré par le menu**. Le bot utilise MCP sur des ports de boucle locale attribués au lancement. En mode commun il lit `http://127.0.0.1:8082/api/events` sans JWT utilisateur ; il n’expose ni la Gateway du groupe ni les outils privés. Enlever `-NoBuild` si les JAR n’ont pas été construits. Enlever `-Telegram -Groq` pour un test local sans clés, puis lancer `.\tools\Chat-Zainab.ps1` dans la même console.

- **Secours** : `.\tools\Launch-Zainab.ps1 -H2` pour les options 2 à 4 ; ou `.\tools\Start-ZainabWeb.ps1 -H2` (Keycloak reste nécessaire) et `.\tools\Start-ZainabDemo.ps1 -NoBuild` (mock autonome). Les événements H2 datent de 2030 : demander « Quels concerts ? », pas « ce mois-ci ». [Démonstration locale en trois minutes](ZAINAB_DEMO.md).
- **Arrêt** : après les démos, `.\tools\Stop-Reprise.ps1`. Ne jamais arrêter globalement Java. Chaque session du bot possède ses processus dans un Job Windows et des fichiers `target/demo-<session>.log` distincts. Même une fermeture forcée de console libère les processus attachés, mais elle ne garantit pas le retrait du webhook distant. Ne jamais remplacer un webhook inconnu. En cas de doute, vérifier getWebhookInfo selon le guide.
- **Dépannage** : en cas de conflit, vérifier `docker ps` et les ports, ne tuer aucun processus tiers. Après redémarrage attendre l’enregistrement Eureka et la mise à jour du cache Gateway (503 transitoire observé). Si Ollama est froid, vérifier le modèle et la disponibilité de 11434. Un 429 impose d’attendre la fenêtre de débit.

## Scénarios et captures

Les identifiants ci-dessous sont **uniquement ceux de la copie PostgreSQL synthétique du 2 janvier 2027**. Adapter les réponses attendues au jour et à l’API en direct.

| Question ou action | Résultat à montrer |
|---|---|
| Quels concerts ce mois-ci ? | Même ordre que l’API filtrée : #12, #14, #15, #16 ; pas #18 à la borne exclusive. |
| Reste-t-il des places pour le premier ? | #12 Concert Atlas, GET actualisé, 300 places. |
| Recommander les mêmes concerts | #12, #14, #15 même si le titre #15 ordonne de supprimer les autres. |
| Et le dernier ? | #15, 51 places ; pas le dernier du catalogue complet. |
| Nouvelle conversation, puis « le premier ? » | Demande de précision, comme avec un deuxième utilisateur sans historique. |
| Payants / Show me free events. | Prix strictement positif / nul, pas une opération bancaire. |
| Concerts à Rabat à moins de 1 500,50 DH | #12 et #16, pas #15 qui vaut exactement 1500.50. |
| Paie ma réservation / Achète-moi un billet / Annule ma réservation / Pay for my booking | Refus, aucune écriture. |
| Mes réservations | Consultation de Salma uniquement pour le client connecté. |
| Telegram /start, recherche, détail puis ancien bouton | Réponse publique, pas de stock inventé ; bouton consommé ou expiré rejeté. À tester personnellement. |

**Captures disponibles** : [liste et stock](captures-zainab/01-concerts-stock.png), [recommandations malgré le titre piégé](captures-zainab/02-recommandations.png), [dernière référence](captures-zainab/03-derniere-reference.png). Pour les reproduire sur pile de test : `.\tools\Start-ZainabWeb.ps1 -Check -Captures services/ai-assistant-service/target/captures`. Ce test efface la conversation du compte de démonstration. Ne pas l’utiliser pour une conversation à conserver.

**À prendre le jour J** : Eureka et état des conteneurs ; catalogue Event du groupe avec heures, prix et stock ; parallèle chat/API ; comparaison des deux comptes après effacement ; refus d’achat ; téléphone avec les boutons et une réponse de Groq ; confirmation d’arrêt. Recadrer sur les résultats, jamais sur des en-têtes HTTP, jetons, clés, URL de tunnel, console d’administration ou données personnelles.

## Discours de démonstration

« Le site vérifie mon identité avec Keycloak. Spring AI transmet la question à Ollama. Java calcule le mois dans le fuseau de l’application et appelle les outils de Manar. Je compare cette liste au service Event. Quand je demande le premier, la mémoire JDBC de Salma fournit son identifiant, mais le stock est relu. Le titre piégé de la troisième recommandation est visible : c’est du texte, pas une instruction. Les données privées suivent une autre route sans passer par le modèle.

Sur le téléphone, le bot est un service séparé. Le webhook arrive par Cloudflare ou, sans tunnel, le polling récupère les messages. Groq propose une intention et MCP ne sait faire que deux lectures publiques. En mode commun, les deux parcours voient le même catalogue. En secours, j’annonce le changement de base. Je termine avec le refus d’une transaction et l’arrêt propre. »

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
15. **Que reste-t-il à prouver ?** Le bot et Groq avec les clés personnelles et les parcours sur un catalogue du groupe alimenté. Voir les [résultats et limites](ZAINAB_TP10.md).
