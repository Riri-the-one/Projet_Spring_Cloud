import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { App } from './app';
import { AuthService } from './core/auth/auth.service';
import { fakeAuth } from './testing';

vi.mock('@microsoft/fetch-event-source', () => ({
  fetchEventSource: () => new Promise(() => {}),
}));

describe('App', () => {
  async function header(username = '', ...roles: string[]): Promise<string> {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([]),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: fakeAuth(username, ...roles) },
      ],
    });
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).match(() => true).forEach((request) => request.flush([]));
    return (fixture.nativeElement as HTMLElement).querySelector('header')?.textContent ?? '';
  }

  it('affiche le catalogue et la connexion à un visiteur', async () => {
    const text = await header();
    expect(text).toContain('TicketFlow');
    expect(text).toContain('S’identifier');
    expect(text).toContain('Créer un compte');
    expect(text).not.toContain('Mes réservations');
    expect(text).not.toContain('Espace organisateur');
  });

  it('affiche le nom, le rôle et le menu client, sans les rôles techniques', async () => {
    const text = await header('salma', 'CUSTOMER', 'offline_access');
    expect(text).toContain('salma');
    expect(text).toContain('CUSTOMER');
    expect(text).toContain('Mes réservations');
    expect(text).not.toContain('Espace organisateur');
    expect(text).not.toContain('offline_access');
  });

  it("réserve l'espace organisateur à karim et amina", async () => {
    const text = await header('karim', 'ORGANIZER');
    expect(text).toContain('Espace organisateur');
    expect(text).not.toContain('Mes réservations');
  });
});
