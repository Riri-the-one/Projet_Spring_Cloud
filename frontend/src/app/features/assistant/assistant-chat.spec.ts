import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AssistantChat } from './assistant-chat';

describe('AssistantChat', () => {
  beforeEach(() => TestBed.configureTestingModule({
    imports: [AssistantChat],
    providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
  }));
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('envoie la question et affiche la réponse comme texte', () => {
    const fixture = TestBed.createComponent(AssistantChat);
    const component = fixture.componentInstance;
    component.draft.set('Des concerts ?');
    component.send();
    const request = TestBed.inject(HttpTestingController).expectOne('/api/assistant/chat');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ message: 'Des concerts ?' });
    request.flush({ answer: '<img src=x onerror=alert(1)> Concert' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.conversation').textContent).toContain('<img src=x onerror=alert(1)> Concert');
    expect(fixture.nativeElement.querySelector('.conversation img')).toBeNull();
  });

  it('affiche les recommandations / efface la conversation avec le serveur', () => {
    const component = TestBed.createComponent(AssistantChat).componentInstance;
    const http = TestBed.inject(HttpTestingController);
    component.draft.set('Concert à Rabat');
    component.send(true);
    http.expectOne('/api/assistant/recommendations').flush({
      picks: [{ eventId: 2, title: 'Concert', reason: 'Rabat' }],
    });
    expect(component.messages()[1].picks?.[0].eventId).toBe(2);
    component.clear();
    const request = http.expectOne('/api/assistant/conversation');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);
    expect(component.messages()).toEqual([]);
  });

  it('restaure le message en cas de 503 et refuse les doublons simultanés', () => {
    const component = TestBed.createComponent(AssistantChat).componentInstance;
    const http = TestBed.inject(HttpTestingController);
    component.draft.set('Places ?');
    component.send();
    component.send();
    http.expectOne('/api/assistant/chat').flush({ detail: 'Modèle indisponible' }, { status: 503, statusText: 'Service Unavailable' });
    expect(component.error()).toBe('Modèle indisponible');
    expect(component.draft()).toBe('Places ?');
    expect(component.messages()).toEqual([]);
    expect(component.busy()).toBe(false);
  });
});
