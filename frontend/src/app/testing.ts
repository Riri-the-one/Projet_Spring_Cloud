import { signal } from '@angular/core';

/** Double d'AuthService : ni Keycloak ni réseau dans les tests. */
export function fakeAuth(username = '', ...roles: string[]) {
  const current = signal(roles);
  return {
    authenticated: () => username !== '',
    username: () => username,
    roles: current,
    hasRole: (role: string) => current().includes(role),
    isCustomer: () => current().includes('CUSTOMER'),
    canManageEvents: () => current().includes('ORGANIZER') || current().includes('ADMIN'),
    accessToken: () => Promise.resolve('jeton-de-test'),
  };
}
