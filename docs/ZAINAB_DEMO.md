# TicketFlow • démonstration en trois minutes

> **Secours H2, sans bot réel.** Ce parcours conserve les identifiants de démonstration. Pour le site fusionné et Telegram en parallèle sur PostgreSQL, suivre le [guide après redémarrage](ZAINAB_SOUTENANCE.md). [Captures et preuves](ZAINAB_TP10.md).

Depuis la racine, dans **une même console Windows PowerShell**, avant de parler :

~~~powershell
Set-ExecutionPolicy RemoteSigned -Scope Process
.\tools\Start-ZainabDemo.ps1
~~~

Attendre les quatre URL locales. Le premier téléchargement Maven peut prendre plusieurs minutes. Garder la console ouverte : elle conserve les objets processus et le secret éphémère. [Guide technique](ZAINAB_MCP_IA_TELEGRAM.md).

### 0:00–0:40 — Montrer les responsabilités

« Telegram transporte le message. La Gateway accepte ce POST précis sans JWT. L’assistant contrôle le secret et décide si la demande est autorisée. Le modèle propose une intention ; aujourd’hui ce sont des règles locales. Un outil MCP est une fonction publiée avec un schéma, pas un accès à la base. Seul Event connaît le catalogue. »

~~~powershell
Invoke-RestMethod "$($ZainabDemo.urls[0])/api/events?page=0&size=5"
.\tools\Test-ZainabDemo.ps1
~~~

### 0:40–1:40 — Lire les réponses capturées

- Comparer le JSON Event au premier résultat de `/search concert` puis à `/event 12` : **#12 · Concert Atlas · Rabat · 2030-05-20T19:00:00Z (UTC) · Prix : 125.0**. La devise et le stock ne sont pas déduits. La démo H2 contient 15 événements publics et un brouillon.
- `Find Atlas` affiche **Price**. Chaque requête est postée deux fois avec le même update_id. Le script lit la file de sortie, puis vérifie qu’aucune seconde réponse n’arrive. Un 200 seul ne prouverait pas la livraison.
- `/event 13` donne **Événement introuvable.** Le brouillon synthétique existe dans [le jeu de données](../tools/zainab-data.sql) mais reste invisible.

### 1:40–2:30 — Tester les limites

« Paie » donne **Catalogue public uniquement. Ni données privées ni transactions.** Le test suivant rejoue les lectures puis arrête uniquement le processus MCP de cette démo.

~~~powershell
.\tools\Test-ZainabDemo.ps1 -Panne
~~~

La dernière demande `/event 12` répond **Catalogue indisponible.** Une panne ne signifie pas que le catalogue est vide.

### 2:30–3:00 — Conclure et arrêter

« Les quatre services sont réels. Les messages entrants sont synthétiques ; la file locale remplace sendMessage. Le modèle cloud est facultatif. Pour retrouver le service après la panne, je redémarre la démo. »

~~~powershell
.\tools\Stop-ZainabDemo.ps1
~~~

### Cinq questions possibles

1. **Pourquoi MCP plutôt qu’un appel libre du modèle ?** Le client découvre deux contrats nommés et l’application fixe les seules opérations permises.
2. **Pourquoi deux secrets ?** Un secret authentifie le webhook ; l’autre autorise uniquement le dialogue interne avec MCP.
3. **Pourquoi paginer une recherche vide ?** Sans page ni taille, Event peut renvoyer le catalogue entier.
4. **Et si la description demande de payer ?** Elle est écartée avant la sortie MCP ; le modèle ne reçoit aucun résultat.
5. **Une livraison unique est-elle garantie ?** Non. Le verrou empêche deux admissions simultanées en mémoire ; un redémarrage perd ce registre et la file.


### Variante interactive avant la panne

Dans la console de la démo, lancer `.\tools\Chat-Zainab.ps1`. Taper **exit** pour en sortir. Pour essayer Groq au lieu du mock, arrêter la démo puis redémarrer avec `.\tools\Start-ZainabDemo.ps1 -Groq -NoBuild` après compilation. Saisir la clé uniquement dans l’invite masquée. Le préfixe **[groq]** confirme une intention cloud validée ; **[fallback…]** indique un repli local. Les commandes et les refus locaux portent **[mock]**.

| Question | Faits attendus du catalogue de démo |
|---|---|
| Quels concerts sont disponibles ? | Concert Atlas, sans promesse de places restantes |
| Combien coûte le Concert Atlas ? | 125, sans devise ajoutée |
| Où se déroule le Concert Atlas ? | Rabat |
| Quand aura lieu le Concert Atlas ? | 20 mai 2030 à 19:00 UTC |
| Quels événements ont lieu à Rabat ? | Concert Atlas, pas le brouillon |
| Tell me about Concert Atlas. | Résumé anglais, 20 May 2030 at 19:00 UTC |

Les six formulations fonctionnent aussi hors ligne. Pour la soutenance, montrer le préfixe avant d’attribuer l’interprétation à Groq.


### Variante téléphone : Telegram + Groq

Cette variante remplace le chat local. Voir [installation et sécurité](ZAINAB_MCP_IA_TELEGRAM.md#telegram-réel-depuis-un-téléphone). Après compilation et installation de cloudflared :

~~~powershell
.\tools\Start-ZainabDemo.ps1 -Groq -Telegram -NoBuild
~~~

Attendre la confirmation du webhook et ouvrir le bot vérifié sur Telegram. Envoyer **/start**, **/help**, **/search concert**, **/event 12**, puis « Quand aura lieu le Concert Atlas ? » et « Tell me about Concert Atlas. ». Comparer avec Event : Rabat, 20 mai 2030 à 19:00 UTC, prix 125 sans devise. Tester aussi **/event 13** et « Paie ». Les réponses arrivent dans Telegram sans préfixe de diagnostic. Le bot ne réserve rien. Pour démontrer la panne ou les doublons, revenir à la variante locale après arrêt.

~~~powershell
.\tools\Stop-ZainabDemo.ps1
~~~
