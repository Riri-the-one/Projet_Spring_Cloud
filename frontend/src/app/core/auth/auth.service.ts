import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { catchError, firstValueFrom, map, of, switchMap } from 'rxjs';

const RETURN_TO = 'ticketflow.returnTo';
const SWITCH_ACCOUNT = 'ticketflow.switchAccount';

/** Lit les rôles dans le payload d'un JWT. Affichage uniquement : le backend fait la vraie sécurité. */
export function rolesOf(token: string | null): string[] {
  if (!token) return [];
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const roles = JSON.parse(atob(payload)).realm_access?.roles;
    return Array.isArray(roles) ? roles : [];
  } catch {
    return [];
  }
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly oidc = inject(OidcSecurityService);
  private readonly router = inject(Router);

  /** Rôles du jeton courant, relus à chaque abonnement (utilisés par roleGuard). */
  readonly roles$ = this.oidc.getAccessToken().pipe(map(rolesOf));

  readonly authenticated = toSignal(
    this.oidc.isAuthenticated$.pipe(map((result) => result.isAuthenticated)),
    { initialValue: false },
  );

  readonly roles = toSignal(
    this.oidc.isAuthenticated$.pipe(
      switchMap(({ isAuthenticated }) => (isAuthenticated ? this.roles$ : of<string[]>([]))),
    ),
    { initialValue: [] as string[] },
  );

  readonly username = toSignal(
    this.oidc.userData$.pipe(
      map(({ userData }) => (userData?.preferred_username as string | undefined) ?? ''),
    ),
    { initialValue: '' },
  );

  /** Nom et e-mail connus de Keycloak (jeton d'identité), pour préremplir le profil client. */
  readonly identity = toSignal(
    this.oidc.userData$.pipe(
      map(({ userData }) => ({
        firstName: (userData?.given_name as string | undefined) ?? '',
        lastName: (userData?.family_name as string | undefined) ?? '',
        email: (userData?.email as string | undefined) ?? '',
      })),
    ),
    { initialValue: { firstName: '', lastName: '', email: '' } },
  );

  /** Appelé une seule fois, au démarrage. Keycloak arrêté : le catalogue public reste utilisable. */
  async init(): Promise<void> {
    const connected = await firstValueFrom(
      this.oidc.checkAuth().pipe(
        map((result) => result.isAuthenticated),
        catchError(() => of(false)),
      ),
    );

    const returnTo = sessionStorage.getItem(RETURN_TO);
    sessionStorage.removeItem(RETURN_TO);
    if (connected && returnTo?.startsWith('/') && !returnTo.startsWith('//')) {
      await this.router.navigateByUrl(returnTo);
    }

    if (sessionStorage.getItem(SWITCH_ACCOUNT)) {
      sessionStorage.removeItem(SWITCH_ACCOUNT);
      if (!connected) this.login();
    }
  }

  hasRole(role: string): boolean {
    return this.roles().includes(role);
  }

  isCustomer(): boolean {
    return this.authenticated() && this.hasRole('CUSTOMER');
  }

  canManageEvents(): boolean {
    return this.authenticated() && (this.hasRole('ORGANIZER') || this.hasRole('ADMIN'));
  }

  /** Redirige vers Keycloak, puis revient sur la page courante. */
  login(): void {
    sessionStorage.setItem(RETURN_TO, this.router.url);
    this.oidc.authorize();
  }

  /** Ouvre le formulaire d'inscription de Keycloak ; le compte créé reçoit le rôle CUSTOMER. */
  register(): void {
    sessionStorage.setItem(RETURN_TO, this.router.url);
    this.oidc.authorize(undefined, { customParams: { prompt: 'create' } });
  }

  /** Supprime les jetons locaux ET termine la session Keycloak. */
  logout(): void {
    this.oidc.logoff().subscribe();
  }

  changeAccount(): void {
    sessionStorage.setItem(SWITCH_ACCOUNT, '1');
    this.logout();
  }

  accessToken(): Promise<string> {
    return firstValueFrom(this.oidc.getAccessToken());
  }
}
