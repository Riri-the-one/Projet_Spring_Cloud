import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, vi } from 'vitest';

import { fakeAuth } from '../../testing';
import { AuthService } from '../auth/auth.service';
import { Bell } from './bell';

const stream = vi.hoisted(() => ({ calls: [] as { url: string; options: any }[] }));
vi.mock('@microsoft/fetch-event-source', () => ({
  fetchEventSource: (url: string, options: any) => {
    stream.calls.push({ url, options });
    return new Promise(() => {});
  },
}));

describe('Bell', () => {
  beforeEach(() => (stream.calls = []));

  async function bell() {
    const auth = fakeAuth('salma', 'CUSTOMER');
    TestBed.configureTestingModule({
      imports: [Bell],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    const fixture = TestBed.createComponent(Bell);
    fixture.detectChanges();
    await vi.waitFor(() => expect(stream.calls).toHaveLength(1));
    return { auth, fixture, backend: TestBed.inject(HttpTestingController), call: stream.calls[0] };
  }

  it('ouvre le flux avec le jeton et compte une nouvelle notification', async () => {
    const { fixture, backend, call } = await bell();
    expect(call.url).toBe('http://localhost:8080/api/notifications/stream');
    expect(call.options.headers.Authorization).toBe('Bearer jeton-de-test');
    backend.expectOne('/api/notifications/me').flush([]);

    call.options.onmessage({ event: 'connected', data: 'ok' });
    expect(fixture.componentInstance.unread()).toBe(0);

    call.options.onmessage({ event: 'notification', data: '{}' });
    backend.expectOne('/api/notifications/me').flush([
      { eventId: 'a', bookingId: 7, kind: 'CONFIRMATION', createdAt: '2026-12-26T20:00:00Z' },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.badge').textContent).toBe('1');

    fixture.componentInstance.toggle();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Réservation confirmée');
    expect(fixture.componentInstance.unread()).toBe(0);
  });

  it('ne réessaie pas après un refus et annule le flux à la déconnexion', async () => {
    const { auth, fixture, call } = await bell();
    await expect(call.options.onopen({ ok: false, status: 403 })).rejects.toThrow('403');
    expect(call.options.signal.aborted).toBe(false);
    auth.roles.set([]);
    fixture.detectChanges();
    expect(call.options.signal.aborted).toBe(true);
  });
});
