import { forkJoin, catchError, of, Subscription } from 'rxjs';
import { Component, computed, Injectable, inject, signal, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';

import { TicketPass, Ticket, TicketEvents } from './ticket-pass';

interface Booking {
  unitPrice: number;
  id: number;
  eventId: number;
  eventTitle: string;
  quantity: number;
  totalPrice: number;
  status: string;
  expiresAt: string;
}

interface SelectedEvent { title: string; price: number; venue: string; startsAt: string }

@Injectable({providedIn: 'root'})
class PaymentSession {
  readonly results = signal<Record<number, string>>({});
}

@Component({
  selector: 'app-customer-space',
  providers: [TicketEvents],
  imports: [TicketPass, CommonModule, FormsModule, RouterLink],
  templateUrl: './customer-space.html',
  styleUrl: './customer-space.css',
})
export class CustomerSpace implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  readonly page = this.route.snapshot.data['page'];
  readonly heading = this.route.snapshot.title?.split(' – ')[1];
  readonly selected = signal<SelectedEvent | null>(null);
  readonly auth = inject(AuthService);

  readonly holder = signal('');
  readonly bookings = signal<Booking[]>([]);
  readonly byId = computed(() => new Map(this.bookings().map(b => [b.id, b])));
  private readonly hiddenKey = 'ticketflow.hiddenBookings.' + this.auth.username();
  private readonly hiddenIds = signal(this.loadHidden());
  readonly visibleBookings = computed(() =>
    this.bookings().filter(b => !this.hiddenIds().has(b.id))
  );

  private loadHidden(): Set<number> {
    try {
      const ids = JSON.parse(localStorage.getItem(this.hiddenKey) ?? '[]');
      return new Set(Array.isArray(ids) ? ids.filter(Number.isSafeInteger) : []);
    } catch {
      return new Set<number>();
    }
  }

  hideOlder(id: number): void {
    const ids = new Set(this.hiddenIds());
    for (const booking of this.bookings()) {
      if (booking.id < id) ids.add(booking.id);
    }
    this.updateHidden(ids);
  }

  restoreBookings(): void {
    this.updateHidden(new Set<number>());
  }

  private updateHidden(ids: Set<number>): void {
    this.hiddenIds.set(ids);
    try {
      localStorage.setItem(this.hiddenKey, JSON.stringify([...ids]));
    } catch {
      this.error.set('Le filtre ne sera pas conservé après rechargement.');
    }
  }

  readonly tickets = signal<Ticket[]>([]);
  readonly message = signal('');
  readonly error = signal('');
  readonly refreshInfo = signal('');
  readonly payments = inject(PaymentSession).results;
  private refreshRequest?: Subscription;
  private timer?: ReturnType<typeof setTimeout>;

  ngOnDestroy(): void {
    clearTimeout(this.timer);
    this.refreshRequest?.unsubscribe();
  }

  readonly busy = signal(false);

  readonly profile = signal<'loading' | 'missing' | 'ready' | 'error'>('loading');
  readonly customer = { firstName: '', lastName: '', email: '' };

  eventId: number | null = null;
  quantity = 1;
  private bookingKey = '';
  private bookingPayload = '';

  ngOnInit(): void {
    const id = Number(this.route.snapshot.queryParamMap.get('eventId'));
    if (this.page === 'new' && Number.isSafeInteger(id) && id > 0) {
      this.eventId = id;
      this.http.get<SelectedEvent>('/api/events/' + id)
        .subscribe({ next: event => this.selected.set(event), error: () => this.eventId = null });
    }
    if (this.page === 'orders' && Number.isSafeInteger(history.state?.created)) {
      this.message.set('Réservation #' + history.state.created + ' créée.');
    }
    if (this.auth.isCustomer()) this.loadProfile();
  }

  loadProfile(): void {
    this.error.set('');
    this.profile.set('loading');
    this.http.get<{firstName: string; lastName: string; email: string}>('/api/customers/me').subscribe({
      next: customer => {
        this.customer.email = customer.email;
        this.holder.set(customer.firstName + ' ' + customer.lastName);
        this.profile.set('ready');
        this.refresh();
      },
      error: e => {
        if (e.status === 404) {
          this.profile.set('missing');
          return;
        }
        this.profile.set('error');
        this.showError(e);
      },
    });
  }

  createProfile(): void {
    if (this.busy()) return;
    this.start();
    this.http.post('/api/customers', this.customer).subscribe({
      next: () => {
        this.profile.set('ready');
        this.holder.set(this.customer.firstName + ' ' + this.customer.lastName);
        this.finish('Profil créé. Vous pouvez réserver.');
      },
      error: e => {
        this.showError(e);
        if (e.status === 409) this.error.set('Profil ou adresse e-mail déjà utilisé.');
      },
    });
  }

  refresh(attempt = 0): void {
    if (this.page === 'profile' || this.page === 'new') return;
    clearTimeout(this.timer);
    this.refreshRequest?.unsubscribe();
    if (!attempt) this.error.set('');
    this.refreshInfo.set('Actualisation en cours…');
    this.refreshRequest = forkJoin({
      bookings: this.http.get<Booking[]>('/api/bookings').pipe(catchError(() => of(null))),
      tickets: this.http.get<Ticket[]>('/api/tickets/me').pipe(catchError(() => of(null))),
    }).subscribe(({ bookings, tickets }) => {
      if (bookings) this.bookings.set(bookings);
      if (tickets) this.tickets.set(tickets);
      if (!bookings || !tickets) {
        const missing = !bookings && !tickets ? 'Commandes et billets' : !bookings ? 'Commandes' : 'Billets';
        this.refreshInfo.set(missing + ' indisponibles. Réessayez dans quelques secondes.');
        return;
      }
      const waiting = bookings.filter(b => this.payments()[b.id] &&
        (b.status === 'PENDING' || (b.status === 'CONFIRMED' &&
          !tickets.some(t => t.bookingId === b.id))));
      if (!waiting.length) {
        this.refreshInfo.set('Dernière actualisation à ' + new Date().toLocaleTimeString('fr-FR'));
        return;
      }
      const ids = waiting.map(b => '#' + b.id).join(', ');
      if (attempt >= 10) {
        this.refreshInfo.set(ids + ' • Traitement toujours en attente. Actualisez sans refaire le paiement.');
        return;
      }
      this.refreshInfo.set(ids + ' • Vérification automatique des commandes et billets…');
      this.timer = setTimeout(() => this.refresh(attempt + 1), 3000);
    });
  }

  reserve(): void {
    if (this.busy()) return;
    if (this.eventId === null || !Number.isInteger(this.eventId) ||
        this.eventId < 1 || !Number.isInteger(this.quantity) ||
        this.quantity < 1 || this.quantity > 10) {
      this.error.set('Veuillez vérifier l’événement et la quantité.');
      return;
    }

    const body = {
      eventId: this.eventId,
      quantity: this.quantity,
    };
    const payload = JSON.stringify(body);
    if (payload !== this.bookingPayload || !this.bookingKey) {
      this.bookingKey = crypto.randomUUID();
      this.bookingPayload = payload;
    }

    this.start();

    this.http.post<Booking>('/api/bookings', body, {
      headers: { 'Idempotency-Key': this.bookingKey },
    }).subscribe({
      next: booking => {
        this.bookingKey = '';
        void this.router.navigate(['/client/reservations'], {
          replaceUrl: true, state: { created: booking.id }
        });
      },
      error: e => this.showError(e),
    });
  }

  pay(booking: Booking, success: boolean): void {
    if (this.busy() || booking.status !== 'PENDING') return;
    this.start();

    this.http.post<{ status: string }>('/api/payments', {
      bookingId: booking.id,
      amount: booking.totalPrice,
      success,
    }).subscribe({
      next: payment => {
        this.payments.update(current => ({ ...current, [booking.id]: payment.status }));
        this.busy.set(false);
        this.refresh();
      },
      error: e => this.showError(e),
    });
  }

  cancel(booking: Booking): void {
    if (this.busy() || booking.status !== 'PENDING') return;
    this.start();

    this.http.post('/api/bookings/' + booking.id + '/cancel', {})
      .subscribe({
        next: () => this.finish('Réservation annulée.'),
        error: e => this.showError(e),
      });
  }

  private start(): void {
    clearTimeout(this.timer);
    this.refreshRequest?.unsubscribe();
    this.refreshInfo.set('');
    this.busy.set(true);
    this.error.set('');
    this.message.set('');
  }

  private finish(message: string): void {
    this.busy.set(false);
    this.message.set(message);
    this.refresh();
  }

  private showError(e: { status: number }, endAction = true): void {
    if (endAction) this.busy.set(false);
    this.error.set(
      e.status === 401 ? 'Veuillez vous connecter.' :
      e.status === 403 ? 'Accès réservé aux clients autorisés.' :
      e.status === 404 ? 'Événement, réservation ou profil client introuvable.' :
      e.status === 409 ? 'Opération impossible : stock ou état de réservation.' :
      e.status === 503 ? 'Service temporairement indisponible.' :
      'Erreur de communication avec le serveur (' + e.status + ').'
    );
  }
}
