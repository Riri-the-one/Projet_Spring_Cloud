# Guide de lancement (PowerShell)

Prérequis : Docker Desktop démarré, JDK 21 dans `JAVA_HOME`, Node.js, Microsoft Edge pour le test navigateur.

Se placer à la racine du dépôt cloné :

```powershell
Set-Location Projet_Spring_Cloud
```

Si PowerShell refuse les scripts, autoriser seulement cette fenêtre :

```powershell
Set-ExecutionPolicy -Scope Process Bypass
```

## Application complète

Démarrer (environ 3 minutes) :

```powershell
.\tools\Start-Reprise.ps1
```

Avant une présentation, remettre un catalogue propre (ferme les événements créés par les tests) :

```powershell
node tools/preparer-demo.mjs
```

Après une modification du code, tout recompiler :

```powershell
.\tools\Start-Reprise.ps1 -Rebuild
```

Lire la configuration dans le dépôt GitHub `ticketflow-config` (TP3) plutôt que dans `infra/config-demo` :

```powershell
.\tools\Start-Reprise.ps1 -ConfigGit
```

Arrêter en gardant les données :

```powershell
.\tools\Stop-Reprise.ps1
```

| Adresse | Rôle |
| --- | --- |
| http://localhost:4200 | application Angular |
| http://localhost:8080/api/events | gateway |
| http://localhost:8761 | Eureka |
| http://localhost:8888/customer-service/default | Config Server |
| http://localhost:8180 | Keycloak (console : `admin` / `admin`) |

Comptes du TP8, mot de passe égal au nom : `salma` et `youssef` (CUSTOMER), `karim` (ORGANIZER), `amina` (ADMIN). Ils sont réservés à cette machine. Un visiteur peut aussi cliquer sur « Créer un compte » : il devient CUSTOMER.

## Tests

Tests Java :

```powershell
.\mvnw.cmd -B -ntp verify
```

Tests Angular :

```powershell
Push-Location frontend; npm ci; npm run build; npm test -- --watch=false; Pop-Location
```

Parcours réel, application démarrée (environ 1 min 30) :

```powershell
node tools/test-reprise.mjs
```

Le même avec la panne d'Event Service du TP5 (environ 2 min 30) :

```powershell
node tools/test-reprise.mjs --panne
```

TP9 dans Edge :

```powershell
Push-Location tools/e2e; npm install; node tp9.mjs; Pop-Location
```

Nouveau client dans Edge : inscription, réservation, puis désabonnement des alertes facultatives :

```powershell
Push-Location tools/e2e; npm install; node inscription.mjs; Pop-Location
```

TP3 :

```powershell
.\tools\Test-Reprise-Tp3.ps1
```

## TP6 et TP7

```powershell
.\tp\tp6-tp7-kafka\Start-TpKafka.ps1
```

```powershell
.\tp\tp6-tp7-kafka\Test-Tp6.ps1
```

```powershell
.\tp\tp6-tp7-kafka\Test-Tp7.ps1
```

```powershell
.\tp\tp6-tp7-kafka\Stop-TpKafka.ps1
```

## En cas de problème

| Message | Solution |
| --- | --- |
| « Ports déjà utilisés » | fermer l'application indiquée ; l'ancienne pile `ticketflow-arij` utilise aussi 8080 et 8180 |
| « Démarrer Docker Desktop » | attendre « Engine running », puis relancer |
| « Services incomplets » | `docker logs ticketflow-reprise-booking-service-1` (changer le nom du service) |
| « mots de passe absents » | restaurer `infra\reprise\.local` ; il va avec les volumes |

Ne jamais utiliser `docker compose down -v` : cela supprimerait les bases.
