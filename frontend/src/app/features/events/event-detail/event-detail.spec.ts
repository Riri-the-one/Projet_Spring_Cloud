import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { EventDetail } from './event-detail';

describe('EventDetail', () => {
  beforeEach(() => TestBed.configureTestingModule({
    imports: [EventDetail],
    providers: [
      provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }) } } },
    ],
  }));
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('désactive la réservation lorsque le stock est épuisé', () => {
    const fixture = TestBed.createComponent(EventDetail);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).expectOne('/api/events/1').flush({
      id: 1, title: 'Concert', venue: 'Rabat', startsAt: '2027-03-01T15:00:00Z', price: 100, remainingSeats: 0,
    });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button.booking-button').disabled).toBe(true);
    expect(fixture.nativeElement.textContent).toContain('Complet');
  });
});
