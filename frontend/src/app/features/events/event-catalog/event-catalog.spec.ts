import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EventCatalog } from './event-catalog';

describe('EventCatalog', () => {
  beforeEach(() => TestBed.configureTestingModule({
    imports: [EventCatalog],
    providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
  }));
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('cumule les filtres puis les conserve à la pagination', () => {
    const component = TestBed.createComponent(EventCatalog).componentInstance;
    const http = TestBed.inject(HttpTestingController);
    component.search('Concert', 'Rabat', '2027-02-01', '2027-02-28', '10', '150', 'CONCERT');
    const request = http.expectOne(r => r.url === '/api/events');
    expect(request.request.params.get('keyword')).toBe('Concert');
    expect(request.request.params.get('venue')).toBe('Rabat');
    expect(request.request.params.get('categorie')).toBe('CONCERT');
    expect(request.request.params.get('minPrice')).toBe('10');
    expect(request.request.params.get('maxPrice')).toBe('150');
    expect(request.request.params.has('from')).toBe(true);
    expect(request.request.params.has('to')).toBe(true);
    request.flush([], { headers: { 'X-Total-Count': '24' } });
    component.loadPage(1);
    const second = http.expectOne(r => r.url === '/api/events');
    expect(second.request.params.get('page')).toBe('1');
    expect(second.request.params.get('venue')).toBe('Rabat');
    second.flush([]);
  });

  it('affiche le stock et la mention Complet', () => {
    const fixture = TestBed.createComponent(EventCatalog);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).expectOne(r => r.url === '/api/events').flush([
      { id: 1, title: 'Concert A', venue: 'Rabat', price: 100, remainingSeats: 2 },
      { id: 2, title: 'Concert B', venue: 'Rabat', price: 100, remainingSeats: 0 },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('2 places restantes');
    expect(fixture.nativeElement.textContent).toContain('Complet');
  });
});
