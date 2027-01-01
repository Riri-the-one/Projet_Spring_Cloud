import { environment } from '../environments/environment';

/** Seules adresses connues d'Angular. Aucun secret : `web-frontend` est un client public (PKCE). */
export const APP = {
  gateway: environment.gateway,
  keycloak: `${environment.keycloak.url}/realms/${environment.keycloak.realm}`,
  clientId: environment.keycloak.clientId,
};
