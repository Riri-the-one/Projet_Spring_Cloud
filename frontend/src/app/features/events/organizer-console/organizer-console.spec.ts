import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AuthService } from '../../../core/auth/auth.service';
import { fakeAuth } from '../../../testing';
import { OrganizerConsole } from './organizer-console';

const EVENT = {
  id: 1, title: 'Concert', status: 'PUBLISHED', description: null, venue: 'Casablanca',
  startsAt: '2099-06-01T20:00:00Z', price: 150, capacity: 10, categorie: null, organizer: 'karim',
};

describe('OrganizerConsole', () => {
  let fixture: ComponentFixture<OrganizerConsole>;
  let backend: HttpTestingController;

  function open(username: string, role: string): string {
    TestBed.configureTestingModule({
      imports: [OrganizerConsole],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: fakeAuth(username, role) },
      ],
    });
    fixture = TestBed.createComponent(OrganizerConsole);
    backend = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    backend.expectOne('/api/events/mine').flush([EVENT]);
    backend.expectOne('/api/bookings/organizer').flush([
      { id: 9, eventId: 1, eventTitle: 'Concert', quantity: 2, totalPrice: 300, status: 'CONFIRMED',
        createdAt: '2026-12-26T20:00:00Z' },
    ]);
    fixture.detectChanges();
    return fixture.nativeElement.textContent;
  }

  it("montre à l'organisateur ses événements et les réservations reçues", () => {
    const text = open('karim', 'ORGANIZER');
    expect(text).toContain('Mes événements');
    expect(text).toContain('Confirmée');
    expect(text).not.toContain('Organisateur : karim');
  });

  it("montre à l'administrateur le nom de l'organisateur", () => {
    const text = open('amina', 'ADMIN');
    expect(text).toContain('Tous les événements');
    expect(text).toContain('Organisateur : karim');
  });

  it('affiche le détail 400 du serveur pour une date passée', () => {
    open('karim', 'ORGANIZER');
    const form = fixture.nativeElement.querySelector('form') as HTMLFormElement;
    const values = { title: 'Ancien', venue: 'Rabat', startsAt: '2020-01-01T10:00', price: '10', capacity: '5' };
    for (const [name, value] of Object.entries(values)) {
      (form.elements.namedItem(name) as HTMLInputElement).value = value;
    }
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    backend
      .expectOne((request) => request.method === 'POST')
      .flush({ detail: 'startsAt : doit être une date future' }, { status: 400, statusText: 'Bad Request' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('startsAt : doit être une date future');
  });
});
