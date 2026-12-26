import { Injectable, signal } from '@angular/core';
import Keycloak from 'keycloak-js';
import { environment } from '../../../environments/environment';
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly keycloak = new Keycloak(environment.keycloak);

  readonly authenticated = signal(false);

  async init(): Promise<void> {
    this.rememberPage();
    const authenticated = await this.keycloak.init({
      onLoad: 'check-sso',
      pkceMethod: 'S256',
      checkLoginIframe: false,
      redirectUri: `${window.location.origin}/`,
    });

    this.authenticated.set(authenticated);
    const target = sessionStorage.getItem('ticketflow.clientPage');
    sessionStorage.removeItem('ticketflow.clientPage');
    if (target && /^\/(customer|client|events)([/?]|$)/.test(target) && window.location.pathname === '/') {
      history.replaceState(history.state, '', target);
    }
    if (sessionStorage.getItem('ticketflow.switchAccount')) {
      sessionStorage.removeItem('ticketflow.switchAccount');
      if (!authenticated) await this.login();
    }
  }

  private rememberPage(): void {
    if (/^\/(customer|client|events)([/?]|$)/.test(location.pathname)) {
      sessionStorage.setItem('ticketflow.clientPage', location.pathname + location.search);
    }
  }

  login(): Promise<void> {
    this.rememberPage();
    return this.keycloak.login({
      redirectUri: `${window.location.origin}/`,
    });
  }
  username(): string {
    return this.keycloak.tokenParsed?.['preferred_username'] ?? 'Compte connecté';
  }

  isCustomer(): boolean {
    return this.authenticated() && this.keycloak.hasRealmRole('CUSTOMER');
  }

  changeAccount(): Promise<void> {
    sessionStorage.setItem('ticketflow.switchAccount', '1');
    return this.logout();
  }

  logout(): Promise<void> {
    return this.keycloak.logout({
      redirectUri: `${window.location.origin}/`,
    });
  }
  async getAccessToken(): Promise<string | null> {
    if (!this.authenticated()) {
      return null;
    }

    try {
      await this.keycloak.updateToken(30);
      return this.keycloak.token ?? null;
    } catch {
      this.keycloak.clearToken();
      this.authenticated.set(false);
      return null;
    }
  }
  canManageEvents(): boolean {
    return this.authenticated() && (
      this.keycloak.hasRealmRole('ORGANIZER') ||
      this.keycloak.hasRealmRole('ADMIN')
    );
  }
}
