import { HttpClient } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, inject, OnInit, signal } from '@angular/core';
import { finalize } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { httpMessage } from '../../../shared/format';

interface CreatedEvent {
  id: number;
  title: string;
  status: string;
  description: string | null;
  venue: string;
  startsAt: string;
  price: number;
  capacity: number;
  categorie: string | null;
  organizer?: string;
}

interface ReceivedBooking {
  id: number;
  eventId: number;
  eventTitle: string;
  quantity: number;
  totalPrice: number;
  status: string;
  createdAt: string;
}

@Component({
  selector: 'app-organizer-console',
  imports: [DatePipe, DecimalPipe],
  templateUrl: './organizer-console.html',
  styleUrl: './organizer-console.css',
})
export class OrganizerConsole implements OnInit {
  private readonly http = inject(HttpClient);
  readonly auth = inject(AuthService);

  readonly saving = signal(false);
  readonly error = signal('');
  readonly createdEvent = signal<CreatedEvent | null>(null);
  readonly editingEvent = signal<CreatedEvent | null>(null);
  readonly myEvents = signal<CreatedEvent[]>([]);
  readonly myEventsLoading = signal(true);
  readonly myEventsError = signal('');
  readonly bookings = signal<ReceivedBooking[]>([]);
  readonly bookingsError = signal('');

  statusLabel(status: string): string {
    switch (status) {
      case 'DRAFT': return 'Brouillon';
      case 'PUBLISHED': return 'Publié';
      case 'CLOSED': return 'Fermé';
      default: return status;
    }
  }

  bookingLabel(status: string): string {
    const labels: Record<string, string> = {
      RESERVING: 'En cours',
      PENDING: 'À payer',
      CONFIRMED: 'Confirmée',
      CANCELLED: 'Annulée',
      EXPIRED: 'Expirée',
    };
    return labels[status] ?? status;
  }

  loadBookings(): void {
    this.bookingsError.set('');
    this.http.get<ReceivedBooking[]>('/api/bookings/organizer').subscribe({
      next: (bookings) => this.bookings.set(bookings),
      error: (response) => this.bookingsError.set(httpMessage(response)),
    });
  }

  ngOnInit(): void {
    this.loadBookings();
    this.http.get<CreatedEvent[]>('/api/events/mine')
      .pipe(finalize(() => this.myEventsLoading.set(false)))
      .subscribe({
        next: (events) => this.myEvents.set(events),
        error: (response) => {
          this.myEventsError.set(httpMessage(response));
        },
      });
  }
  edit(event: CreatedEvent): void {
    this.error.set('');
    this.editingEvent.set(event);
  }

  localDateTime(value: string): string {
    const date = new Date(value);
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
    return local.toISOString().slice(0, 16);
  }
  create(event: Event, form: HTMLFormElement): void {
    event.preventDefault();

    if (this.saving() || !form.reportValidity()) {
      return;
    }

    const editing = this.editingEvent();
    const fields = new FormData(form);
    const enteredDate = String(fields.get('startsAt') ?? '');
    const startsAt = new Date(enteredDate);

    this.error.set('');

    // La règle « date future » appartient au serveur : sa réponse 400 est affichée telle quelle.
    if (!Number.isFinite(startsAt.getTime())) {
      this.error.set('Choisis une date et une heure.');
      return;
    }

    const payload = {
      title: String(fields.get('title') ?? '').trim(),
      description: String(fields.get('description') ?? '').trim(),
      venue: String(fields.get('venue') ?? '').trim(),
      startsAt: editing && enteredDate === this.localDateTime(editing.startsAt)
        ? editing.startsAt
        : startsAt.toISOString(),
      price: Number(fields.get('price')),
      capacity: Number(fields.get('capacity')),
      categorie: editing?.categorie ?? null,
    };

    const request = editing
      ? this.http.put<CreatedEvent>(`/api/events/${editing.id}`, payload)
      : this.http.post<CreatedEvent>('/api/events', payload);

    this.saving.set(true);
    request.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: (saved) => {
        this.createdEvent.set(saved);
        this.myEvents.update((events) => editing
          ? events.map((item) => item.id === saved.id ? saved : item)
          : [...events, saved]);
        this.editingEvent.set(null);
        form.reset();
      },
      error: (response) => {
        this.error.set(httpMessage(response));
      },
    });
  }
  publish(id: number): void {
    if (this.saving()) {
      return;
    }

    this.error.set('');
    this.saving.set(true);

    this.http.post<CreatedEvent>(`/api/events/${id}/publish`, null)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (published) => {
          this.createdEvent.set(published);
          this.myEvents.update((events) =>
            events.map((event) => event.id === published.id ? published : event),
          );
        },
        error: (response) => {
          this.error.set(httpMessage(response));
        },
      });
  }
  close(id: number): void {
    if (this.saving()) {
      return;
    }

    this.error.set('');
    this.saving.set(true);

    this.http.post<CreatedEvent>(`/api/events/${id}/close`, null)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (closed) => {
          this.createdEvent.set(closed);
          this.myEvents.update((events) =>
            events.map((event) => event.id === closed.id ? closed : event),
          );
        },
        error: (response) => {
          this.error.set(httpMessage(response));
        },
      });
  }
}
