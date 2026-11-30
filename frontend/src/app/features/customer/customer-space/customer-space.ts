import { Component, inject, signal, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';

interface Booking {
  id: number;
  eventId: number;
  eventTitle: string;
  quantity: number;
  totalPrice: number;
  status: string;
  expiresAt: string;
}

interface Ticket {
  id: number | string;
  bookingId: number;
  eventId: number;
  status: string;
  validUntil?: string;
}

@Component({
  selector: 'app-customer-space',
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './customer-space.html',
  styleUrl: './customer-space.css',
})
export class CustomerSpace implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly route = inject(ActivatedRoute);
  readonly auth = inject(AuthService);

  readonly bookings = signal<Booking[]>([]);
  readonly tickets = signal<Ticket[]>([]);
  readonly message  readonly message  readonly message  readonly mreadonly busy = signal(false);

  eventId: number | null = null;
  quantity = 1;
  private bookingKey = '';
  private bookingPayload = '';

  ngOnInit(): void {
    const id = Number(this.route.snapshot.queryParamMap.get('eventId'));
    if (id > 0) this.eventId = id;
    if (this.auth.authenticated()) this.refresh();
  }

  refresh(): void {
    this.http.get<Booking[]>('/api/bookings').subscribe({
      next: data => this.bookings.set(data),
      error: e => this.showError(e),
    });

    this.http.get<Ticket[]>('/api/tickets/me').subscribe({
      next: data => this.tickets.set(data),
      error: e => this.showError(e),
    });
  }

  reserve(): void {
    if (this.busy()    if (this.busy()    if (this.busy()    r.isInteger(this.eventId) ||
        this.eventId < 1 || !Number.isInteger(this.quantity) ||
        this.quantity < 1 || this.quantity > 10) {
      this.error.set('Veuillez vérifier l’événement et la quantité.');
      return;
    }

    const body = {
      eventId: this.eventId,
      quantity: this.quantity,
    };
    };
uantity: this.quantitringify(body);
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
        this.finish('Réservation #' + booking.id + ' créée.');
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
        this.finish('Paiement : ' + payment.status +
          '. Actualisez pour vérifier la confirmation et les billets.');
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
    this.busy.set(true);
    this.error.set('');
    this.message.set('');
  }

  private finish(message: string): void {
    this.busy.set(false);
    this.message.set(message);
    this.refresh();
  }

  private showError(e: any): void {
    this.busy.set(false);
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
