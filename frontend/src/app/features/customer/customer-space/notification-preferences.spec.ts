import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { NotificationPreferences } from './notification-preferences';

describe('NotificationPreferences', () => {
  function open() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(NotificationPreferences);
    const backend = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    backend.expectOne('/api/notifications/preferences').flush({ cancellations: true, live: true });
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const boxes = () => [...page.querySelectorAll('input')].map((box) => box.checked);
    return { fixture, backend, page, boxes };
  }

  it('désabonne de tout le facultatif en un clic', () => {
    const { fixture, backend, page, boxes } = open();
    expect(boxes()).toEqual([true, true]);
    page.querySelector('button')!.click();
    const request = backend.expectOne({ method: 'PUT', url: '/api/notifications/preferences' });
    expect(request.request.body).toEqual({ cancellations: false, live: false });
    request.flush({ cancellations: false, live: false });
    fixture.detectChanges();
    expect(boxes()).toEqual([false, false]);
    expect(page.textContent).toContain('Préférences enregistrées.');
    expect(page.querySelector('button')).toBeNull();
  });

  it("revient à l'état enregistré quand le serveur refuse", () => {
    const { fixture, backend, page, boxes } = open();
    page.querySelectorAll('input')[1].click();
    fixture.detectChanges();
    const request = backend.expectOne({ method: 'PUT', url: '/api/notifications/preferences' });
    expect(request.request.body).toEqual({ cancellations: true, live: false });
    request.flush(null, { status: 503, statusText: 'indisponible' });
    fixture.detectChanges();
    expect(boxes()).toEqual([true, true]);
    expect(page.querySelector('[role=alert]')).not.toBeNull();
  });
});
