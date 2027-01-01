import { HttpClient } from '@angular/common/http';
import { Component, inject, OnInit, signal } from '@angular/core';

import { httpMessage } from '../../../shared/format';

export interface Preferences {
  cancellations: boolean;
  live: boolean;
}

const URL = '/api/notifications/preferences';

/** Préférences de la page profil. Le serveur les applique : le navigateur ne filtre rien. */
@Component({
  selector: 'app-notification-preferences',
  template: `
    <article class="panel">
      <h2>Mes notifications</h2>
      <p>Les confirmations et les paiements refusés sont toujours envoyés.</p>
      @if (choice(); as current) {
        <label>
          <input type="checkbox" [checked]="current.cancellations" [disabled]="busy()"
            (change)="save({ cancellations: !current.cancellations, live: current.live })" />
          Annulations de réservation
        </label>
        <label>
          <input type="checkbox" [checked]="current.live" [disabled]="busy()"
            (change)="save({ cancellations: current.cancellations, live: !current.live })" />
          Alertes en direct sur la cloche
        </label>
        @if (current.cancellations || current.live) {
          <button type="button" class="tf-secondary" [disabled]="busy()"
            (click)="save({ cancellations: false, live: false })">
            Me désabonner des alertes facultatives
          </button>
        }
      } @else if (error()) {
        <button type="button" class="tf-secondary" (click)="load()">Réessayer</button>
      }
      @if (message()) { <p class="tf-success" role="status">{{ message() }}</p> }
      @if (error()) { <p class="tf-error" role="alert">{{ error() }}</p> }
    </article>
  `,
  styles: `
    .panel { padding: 24px; margin: 24px 0; border: 1px solid var(--line); border-radius: 12px;
      background: var(--surface); color: var(--text); }
    label { display: flex; align-items: center; gap: .6rem; margin: 14px 0; font-weight: 600; cursor: pointer; }
    input { width: 1.1rem; height: 1.1rem; margin: 0; }
    [role] { margin-top: 14px; }
  `,
})
export class NotificationPreferences implements OnInit {
  private readonly http = inject(HttpClient);

  readonly choice = signal<Preferences | null>(null);
  readonly busy = signal(false);
  readonly message = signal('');
  readonly error = signal('');

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.error.set('');
    this.http.get<Preferences>(URL).subscribe({
      next: (choice) => this.choice.set(choice),
      error: (e) => this.error.set(httpMessage(e)),
    });
  }

  save(wanted: Preferences): void {
    const previous = this.choice();
    this.busy.set(true);
    this.message.set('');
    this.error.set('');
    this.choice.set(wanted);
    this.http.put<Preferences>(URL, wanted).subscribe({
      next: (saved) => {
        this.choice.set(saved);
        this.busy.set(false);
        this.message.set('Préférences enregistrées.');
      },
      error: (e) => {
        this.choice.set(previous); // La case revient à l'état réellement enregistré.
        this.busy.set(false);
        this.error.set(httpMessage(e));
      },
    });
  }
}
