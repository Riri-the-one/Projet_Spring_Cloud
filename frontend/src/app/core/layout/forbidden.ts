import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { AuthService } from '../auth/auth.service';

@Component({
  selector: 'app-forbidden',
  imports: [RouterLink],
  template: `
    <section class="tf-state" role="alert">
      <h1>Accès refusé</h1>
      <p>
        @if (auth.authenticated()) {
          Le compte {{ auth.username() }} n'a pas le rôle nécessaire pour cette page.
        } @else {
          Cette page demande un rôle particulier.
        }
      </p>
      <p><a routerLink="/events">Retour aux événements</a></p>
    </section>
  `,
  styles: `
    section { display: grid; gap: 1rem; }
  `,
})
export class Forbidden {
  readonly auth = inject(AuthService);
}
