# 06. Fusion vers `main`

La branche finale est **`integration/ticketflow-final-main`**. Elle part de `integration/salma-groupe` (`702a868`) et contient `main` : la fusion ne produit pas de conflit tant que `main` ne bouge pas.

## Avant de fusionner

1. Les vérifications GitHub Actions de la PR sont vertes.
2. Salma, Manar et Zainab ont relu les points ci-dessous.
3. Personne n'a poussé de nouveau travail à intégrer (`git fetch origin`, puis `git log origin/integration/ticketflow-final-main..origin/<branche>`).

## Fusionner

Sur la page de la PR, choisir **« Create a merge commit »**. Ne pas choisir « Squash » : les commits de chaque membre disparaîtraient de `main`, et les PR #21 et #23 ne seraient pas reconnues comme intégrées.

Ensuite, vérifier `main` :

```powershell
git switch main
```

```powershell
git pull
```

```powershell
.\mvnw.cmd -B -ntp verify
```

```powershell
.\tools\Start-Reprise.ps1 -Rebuild
```

```powershell
node tools/test-reprise.mjs --panne
```

En cas de problème, utiliser le bouton « Revert » de la PR. Ne pas réécrire l'historique.

## À décider avec le groupe

| Avec | Sujet | Pourquoi |
| --- | --- | --- |
| Salma | Lire la réservation d'un autre client renvoie maintenant 403 au lieu de 404 | demandé par le TP8 ; un de ses tests a été adapté |
| Salma | Le circuit breaker est réactivé | Feign enveloppe désormais ses erreurs ; deux assertions de `EventClientContractTest` adaptées |
| Salma | Booking crée ses tables avec `ddl-auto=update`, sans Flyway | fonctionne, mais les autres services utilisent des migrations |
| Salma et Manar | `keycloak-js` est remplacé par `angular-auth-oidc-client` | demandé par le TP9 ; fichiers d'authentification modifiés |
| Manar | Migration `V4__add_event_owner_name.sql` | vérifier qu'elle n'a pas une autre `V4` en cours |
| Manar | Client Keycloak `web-frontend` au lieu de `ticketflow-web` | nom imposé par le TP9 ; le realm du groupe n'est pas modifié |
| Zainab | Le dépôt de configuration active le circuit breaker, la configuration native ne le faisait pas | garder les deux cohérents |
| Zainab | `api-gateway.yml` du dépôt de configuration ne déclare que `customer-service` | sans effet désormais ; y ajouter les autres routes ou retirer cette liste éviterait la confusion |

## Branches après la fusion

Rien n'est supprimé pour l'instant. Toutes ces branches sont entièrement contenues dans la branche finale (`git rev-list --count integration/ticketflow-final-main..<branche>` renvoie 0) et pourront être archivées après la remise :

- toutes les `feature/arij-*`, `feature/manar-*`, `feature/salma-*` et `fix/arij-ci-tests` ;
- `integration/salma-e2e`, `integration/ticketflow-complete`, `integration/salma-groupe` ;
- localement : `integration/arij-reprise-tp1-tp9` et `integration/arij-salma-kafka-e2e`.

Les PR #21 et #23 sont contenues dans la branche finale. GitHub devrait les marquer comme fusionnées avec elle ; sinon, les fermer en citant la PR finale.

Le worktree local `target/ticketflow-demo` contient 26 modifications non commitées d'une ancienne démonstration, et `target/arij-validation/integration-93363288` une ancienne validation. Leur contenu utile est repris sous une forme plus récente. Les garder jusqu'à l'accord d'Arij.
