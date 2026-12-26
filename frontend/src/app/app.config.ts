import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideRouter, withInMemoryScrolling } from '@angular/router';
import { authInterceptor, LogLevel, provideAuth } from 'angular-auth-oidc-client';

import { APP } from './app-config';
import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';
import { gatewayInterceptor } from './core/auth/gateway.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // L'ordre compte : l'adresse de la gateway d'abord, le jeton ensuite.
    provideHttpClient(withInterceptors([gatewayInterceptor, authInterceptor()])),
    provideRouter(routes, withInMemoryScrolling({ scrollPositionRestoration: 'enabled' })),
    provideAuth({
      config: {
        authority: APP.keycloak,
        clientId: APP.clientId,
        redirectUrl: window.location.origin,
        postLogoutRedirectUri: window.location.origin,
        responseType: 'code', // Authorization Code ; la bibliothèque ajoute PKCE S256.
        scope: 'openid profile email',
        silentRenew: true,
        useRefreshToken: true,
        renewTimeBeforeTokenExpiresInSeconds: 30,
        ignoreNonceAfterRefresh: true,
        secureRoutes: [`${APP.gateway}/`], // Le jeton ne part jamais vers un autre domaine.
        logLevel: LogLevel.Warn,
      },
    }),
    // Lit ?code=... ou restaure la session AVANT la première page : les guards connaissent alors l'utilisateur.
    provideAppInitializer(() => inject(AuthService).init()),
  ],
};
