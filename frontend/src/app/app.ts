import { Component, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { AuthService } from './core/auth/auth.service';
import { Bell } from './core/layout/bell';

@Component({
  selector: 'app-root',
  imports: [Bell, RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  protected readonly title = signal('ticketflow-web');
  readonly auth = inject(AuthService);
  /** Masque les rôles techniques de Keycloak (offline_access, uma_authorization...). */
  readonly businessRoles = ['ADMIN', 'ORGANIZER', 'CUSTOMER'];
}
