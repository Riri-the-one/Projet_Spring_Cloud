import { HttpClient } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { Component, effect, inject, OnDestroy, signal, untracked } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { fetchEventSource } from '@microsoft/fetch-event-source';
import { filter } from 'rxjs';

import { APP } from '../../app-config';
import { AuthService } from '../auth/auth.service';

export interface TicketNotification {
  eventId: string;
  bookingId: number;
  kind: string;
  createdAt: string;
}

const LABELS: Record<string, string> = {
  CONFIRMATION: 'Réservation confirmée',
  CANCELLATION: 'Réservation annulée',
  FAILURE: 'Paiement refusé',
};

/** Refus du serveur (401, 403, 404) : réessayer en boucle ne servirait à rien. */
class FatalError extends Error {}

/** Cloche : l'historique vient de GET /me, le flux SSE dit seulement « il y a du nouveau ». */
@Component({
  selector: 'app-bell',
  imports: [DatePipe],
  template: `
    <button
      type="button"
      class="tf-secondary bell"
      [attr.aria-expanded]="open()"
      [attr.aria-label]="'Notifications, ' + unread() + ' non lue(s)'"
      (click)="toggle()"
    >
      <span aria-hidden="true">🔔</span>
      @if (unread()) {
        <span class="badge">{{ unread() }}</span>
      }
    </button>
    @if (open()) {
      <div class="menu" role="region" aria-label="Dernières notifications">
        @for (item of items().slice(0, 6); track item.eventId) {
          <p>
            <strong>{{ label(item.kind) }}</strong>
            <span>n° {{ item.bookingId }} · {{ item.createdAt | date: 'dd/MM HH:mm' }}</span>
          </p>
        } @empty {
          <p>Aucune notification.</p>
        }
      </div>
    }
  `,
  styles: `
    :host { position: relative; }
    .bell { position: relative; padding: .55rem .75rem; }
    .badge { position: absolute; top: -.4rem; right: -.4rem; min-width: 1.25rem; padding: 0 .3rem;
      border-radius: 1rem; background: #be123c; color: white; font-size: .75rem; line-height: 1.25rem; }
    .menu { position: absolute; z-index: 10; right: 0; top: calc(100% + .5rem); width: 17rem; padding: .4rem 1rem;
      background: var(--surface-raised); border: 1px solid var(--line); border-radius: var(--radius); }
    .menu p { padding: .6rem 0; font-size: .88rem; }
    .menu p + p { border-top: 1px solid var(--line); }
    .menu span { display: block; color: var(--muted); font-size: .8rem; }
    @media (max-width: 660px) { .menu { right: auto; left: 0; } }
  `,
})
export class Bell implements OnDestroy {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private stop?: AbortController;

  readonly items = signal<TicketNotification[]>([]);
  readonly unread = signal(0);
  readonly open = signal(false);

  constructor() {
    // Connecté : on charge l'historique et on ouvre le flux. Déconnecté : on ferme le flux.
    effect(() => {
      const customer = this.auth.isCustomer();
      untracked(() => (customer ? this.start() : this.disconnect()));
    });

    // À chaque changement de page. Un nouveau client n'a pas encore de profil : le flux est refusé, on réessaie en changeant de page.
    inject(Router)
      .events.pipe(
        filter((event) => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => {
        this.open.set(false); // Le menu ne doit pas masquer la page suivante.
        if (this.auth.isCustomer() && !this.stop) this.start();
      });
  }

  ngOnDestroy(): void {
    this.disconnect();
  }

  label(kind: string): string {
    return LABELS[kind] ?? kind;
  }

  toggle(): void {
    this.open.update((value) => !value);
    if (!this.open()) return;
    this.unread.set(0);
    this.refresh(); // Alertes en direct coupées : la liste doit quand même être à jour.
  }

  private start(): void {
    this.refresh();
    void this.connect();
  }

  private refresh(): void {
    this.http.get<TicketNotification[]>('/api/notifications/me').subscribe({
      next: (items) => this.items.set(items),
      error: () => {}, // Pas de profil client ou service arrêté : la cloche reste vide.
    });
  }

  private async connect(): Promise<void> {
    this.disconnect();
    const controller = new AbortController();
    this.stop = controller;
    try {
      // Le serveur ferme le flux à l'expiration du jeton : on rouvre alors avec le jeton renouvelé.
      while (!controller.signal.aborted) {
        const token = await this.auth.accessToken();
        if (!token) break;
        await fetchEventSource(`${APP.gateway}/api/notifications/stream`, {
          headers: { Authorization: `Bearer ${token}` }, // Impossible avec EventSource.
          signal: controller.signal,
          openWhenHidden: true,
          onopen: async (response) => {
            // Relancer ici réutiliserait l'ancien jeton : toute erreur HTTP sort de la bibliothèque.
            if (!response.ok) throw new FatalError(`flux refusé (${response.status})`);
          },
          onmessage: (message) => {
            if (message.event !== 'notification') return;
            if (!this.open()) this.unread.update((count) => count + 1);
            this.refresh();
          },
          onerror: (error) => {
            throw error;
          },
        });
        await new Promise((resolve) => setTimeout(resolve, 1000));
      }
    } catch (error) {
      if (!controller.signal.aborted && !(error instanceof FatalError)) {
        // Coupure réseau : nouvel essai dans 5 s, sauf déconnexion entre-temps.
        setTimeout(() => {
          if (this.stop === controller) void this.connect();
        }, 5000);
        return;
      }
    }
    if (this.stop === controller) this.stop = undefined;
  }

  private disconnect(): void {
    this.stop?.abort();
    this.stop = undefined;
    if (!this.auth.isCustomer()) {
      this.items.set([]);
      this.unread.set(0);
      this.open.set(false);
    }
  }
}
