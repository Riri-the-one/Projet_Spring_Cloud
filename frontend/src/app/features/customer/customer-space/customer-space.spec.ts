import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';

import { AuthService } from '../../../core/auth/auth.service';
import { fakeAuth } from '../../../testing';
import { CustomerSpace } from './customer-space';

describe('CustomerSpace sans profil client', () => {
  function open(page: string, status = 404) {
    const identity = () => ({ firstName: 'Youssef', lastName: 'Client', email: 'youssef@ticketflow.test' });
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { ...fakeAuth('youssef', 'CUSTOMER'), identity } },
        { provide: ActivatedRoute, useValue: { snapshot: { data: { page }, queryParamMap: new Map() } } },
      ],
    });
    const fixture = TestBed.createComponent(CustomerSpace);
    fixture.detectChanges();
    const backend = TestBed.inject(HttpTestingController);
    backend.expectOne('/api/customers/me').flush(null, { status, statusText: 'erreur' });
    fixture.detectChanges();
    backend.verify(); // Aucun autre appel : Booking et Ticket répondraient 404 sans profil.
    return fixture.nativeElement as HTMLElement;
  }

  it('montre une liste vide dans les réservations et les billets', () => {
    const orders = open('orders');
    expect(orders.textContent).toContain('Aucune réservation pour le moment.');
    expect(orders.querySelector('form')).toBeNull();
    TestBed.resetTestingModule();
    const tickets = open('tickets');
    expect(tickets.textContent).toContain('Aucun billet pour le moment.');
    expect(tickets.querySelector('form')).toBeNull();
  });

  it('demande le profil pour réserver et dans « Mon profil »', () => {
    expect(open('new').querySelector('form')).not.toBeNull();
    TestBed.resetTestingModule();
    expect(open('profile').querySelector('form')).not.toBeNull();
  });

  it('ne présente pas une panne comme une liste vide', () => {
    const page = open('orders', 503);
    expect(page.textContent).not.toContain('Aucune réservation');
    expect(page.textContent).toContain('Réessayer');
  });
});
