import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { autoLoginPartialRoutesGuard } from 'angular-auth-oidc-client';
import { map, take } from 'rxjs';

import { AuthService } from './auth.service';

/** Non connecté : redirection vers Keycloak, puis retour sur la page demandée. */
export const authGuard: CanActivateFn = (route, state) =>
  // Les `data` de nos routes ne concernent pas Keycloak : on ne les transmet pas à la bibliothèque.
  autoLoginPartialRoutesGuard({ ...route, data: undefined } as never, state);

/** Laisse passer si l'utilisateur a AU MOINS un des rôles, sinon page « Accès refusé ». */
export const roleGuard =
  (...wanted: string[]): CanActivateFn =>
  () => {
    const router = inject(Router);
    return inject(AuthService).roles$.pipe(
      take(1),
      map((roles) => wanted.some((role) => roles.includes(role)) || router.parseUrl('/forbidden')),
    );
  };
