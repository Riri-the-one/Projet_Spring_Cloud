import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { DatePipe } from '@angular/common';
import { categoryLabel } from '../event-presentation';
interface CatalogEvent {
  id: number;
  title: string;
  venue: string;
  price: number;
  startsAt?: string;
  categorie?: string | null;
  remainingSeats?: number;
}

@Component({
  selector: 'app-event-catalog',
  imports: [RouterLink, DatePipe],
  templateUrl: './event-catalog.html',
  styleUrl: './event-catalog.css',
})
export class EventCatalog implements OnInit {
  private readonly http = inject(HttpClient);

  readonly categoryLabel = categoryLabel;
  readonly events = signal<CatalogEvent[]>([]);
  readonly loading = signal(true);
  readonly error = signal('');
  readonly page = signal(0);
  readonly totalPages = signal(0);
  private readonly pageSize = 10;
  readonly categories = ['CONCERT', 'CONFERENCE', 'FESTIVAL', 'SPECTACLE', 'SPORT', 'AUTRE'];
  readonly filterError = signal('');
  private filters = new HttpParams();
  private request?: Subscription;
  private readonly destroyRef = inject(DestroyRef);
  ngOnInit(): void {
    this.loadPage(0);
  }

  search(keyword: string, venue = '', from = '', through = '', min = '', max = '', categorie = ''): void {
    this.filterError.set('');
    if ((from && through && from > through) || (min && max && Number(min) > Number(max))
        || (min !== '' && Number(min) < 0) || (max !== '' && Number(max) < 0)) {
      this.filterError.set('Vérifiez les dates et les tarifs minimum et maximum.');
      return;
    }
    let params = new HttpParams().set('keyword', keyword.trim());
    if (venue.trim()) params = params.set('venue', venue.trim());
    // Les dates choisies représentent des journées complètes dans le fuseau du navigateur.
    if (from) params = params.set('from', new Date(from + 'T00:00:00').toISOString());
    if (through) {
      const end = new Date(through + 'T00:00:00');
      end.setDate(end.getDate() + 1);
      params = params.set('to', end.toISOString());
    }
    if (min !== '') params = params.set('minPrice', min);
    if (max !== '') params = params.set('maxPrice', max);
    if (categorie) params = params.set('categorie', categorie);
    this.filters = params;
    this.loadPage(0);
  }

  loadPage(page: number): void {
    this.loading.set(true);
    this.error.set('');

    this.request?.unsubscribe();
    this.request = this.http.get<CatalogEvent[]>('/api/events', {
      params: this.filters.set('page', page).set('size', this.pageSize),
      observe: 'response',
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (response) => {
        this.events.set(response.body ?? []);
        this.page.set(page);

        const total = Number(response.headers.get('X-Total-Count') ?? '0');
        this.totalPages.set(Math.ceil(total / this.pageSize));
        this.loading.set(false);
      },
      error: () => {
        this.error.set('Impossible de charger les événements.');
        this.loading.set(false);
      },
    });
  }
}
