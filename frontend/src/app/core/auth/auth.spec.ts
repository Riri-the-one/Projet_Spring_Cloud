import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, RouterStateSnapshot, UrlTree } from '@angular/router';
import { firstValueFrom, Observable, of } from 'rxjs';

import { routes } from '../../app.routes';
import { httpMessage } from '../../shared/format';
import { AuthService, rolesOf } from './auth.service';
import { gatewayInterceptor } from './gateway.interceptor';
import { authGuard, roleGuard } from './guards';

const jwt = (payload: object) =>
  `e30.${btoa(JSON.stringify(payload)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')}.x`;

describe('rolesOf', () => {
  it('lit realm_access.roles', () => {
    expect(rolesOf(jwt({ realm_access: { roles: ['CUSTOMER'] } }))).toEqual(['CUSTOMER']);
  });

  it('rend une liste vide pour un jeton absent, illisible ou sans rôle', () => {
    expect([rolesOf(null), rolesOf('abc'), rolesOf(jwt({}))]).toEqual([[], [], []]);
  });
});

describe('roleGuard', () => {
  const run = (roles: string[], ...wanted: string[]) => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthService, useValue: { roles$: of(roles) } }],
    });
    return TestBed.runInInjectionContext(() =>
      firstValueFrom(
        roleGuard(...wanted)({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot) as Observable<
          boolean | UrlTree
        >,
      ),
    );
  };

  it('laisse passer un des rôles demandés', async () => {
    expect(await run(['ADMIN'], 'ORGANIZER', 'ADMIN')).toBe(true);
  });

  it('redirige vers /forbidden sinon', async () => {
    expect(String(await run(['CUSTOMER'], 'ORGANIZER', 'ADMIN'))).toBe('/forbidden');
  });

  it("protège toutes les pages client et organisateur, authGuard d'abord", () => {
    const guarded = routes.filter((route) => /^(client|organizer)\//.test(route.path ?? ''));
    expect(guarded).toHaveLength(5);
    for (const route of guarded) expect(route.canActivate?.[0]).toBe(authGuard);
    expect(routes.find((route) => route.path === 'events')?.canActivate).toBeUndefined();
  });
});

describe('gatewayInterceptor', () => {
  it("envoie /api vers la gateway et laisse les autres adresses intactes", () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([gatewayInterceptor])), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpClient);
    const backend = TestBed.inject(HttpTestingController);
    http.get('/api/events').subscribe();
    http.get('https://exemple.test/api/x').subscribe();
    backend.expectOne('http://localhost:8080/api/events').flush([]);
    backend.expectOne('https://exemple.test/api/x').flush([]);
  });
});

describe('httpMessage', () => {
  it('distingue 400, 401, 403, 404, 409 et la gateway arrêtée', () => {
    expect(httpMessage({ status: 400, error: { detail: 'startsAt : date passée' } })).toBe('startsAt : date passée');
    expect(httpMessage({ status: 401 })).toContain('reconnectez-vous');
    expect(httpMessage({ status: 403 })).toContain('Action refusée');
    expect(httpMessage({ status: 404 })).toBe('Introuvable.');
    expect(httpMessage({ status: 409 })).toContain('Conflit');
    expect(httpMessage({ status: 0, error: null })).toContain('injoignable');
  });
});
