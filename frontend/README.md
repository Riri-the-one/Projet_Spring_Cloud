# Interface Angular de TicketFlow

Angular 21. La connexion passe par Keycloak (code + PKCE, client `web-frontend`) et tous les appels passent par la gateway.

| Dossier | Contenu |
| --- | --- |
| `src/app/core` | connexion, guards, intercepteur, en-tête, cloche de notifications |
| `src/app/features/events` | catalogue, détail, espace organisateur |
| `src/app/features/customer` | réservations, paiement, billets (QR, PDF) |

Développement, avec les services démarrés et le port 4200 libre :

```powershell
npm ci
```

```powershell
npm start
```

Tests et compilation :

```powershell
npm test -- --watch=false
```

```powershell
npm run build
```

## Visuels du catalogue

Les photos d’illustration proviennent d’Unsplash et ne représentent pas
nécessairement les événements réels. Les visuels s’adaptent à la catégorie
renvoyée par l’API, sans modifier les données. Les photos sont intégrées au dossier public/images ; aucun accès à
Unsplash n’est nécessaire pendant l’utilisation de l’application.

- Concert : [Yvette de Wit](https://unsplash.com/photos/group-of-people-attending-a-performance-8XLapfNMW04)
- Sport : [Jonny Gios](https://unsplash.com/photos/FRc6Wz2tAjk)
- Scène : [Photo de spectacle](https://unsplash.com/photos/people-standing-on-stage-with-lights-turned-on-during-nighttime-PFfA3xlHFbQ)
