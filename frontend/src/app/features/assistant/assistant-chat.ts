import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

interface Pick { eventId: number; title: string; reason: string; }
interface Message { role: 'user' | 'assistant'; text: string; picks?: Pick[]; }

@Component({
  selector: 'app-assistant-chat',
  imports: [RouterLink],
  templateUrl: './assistant-chat.html',
  styleUrl: './assistant-chat.css',
})
export class AssistantChat {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  readonly messages = signal<Message[]>([]);
  readonly draft = signal('');
  readonly busy = signal(false);
  readonly error = signal('');

  send(recommend = false): void {
    const message = this.draft().trim();
    if (this.busy() || !message || message.length > 500) return;
    this.messages.update(messages => [...messages, { role: 'user', text: message }]);
    this.draft.set('');
    this.error.set('');
    this.busy.set(true);
    if (recommend) {
      this.http.post<{ picks: Pick[] }>('/api/assistant/recommendations', { wish: message })
        .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
          next: ({ picks }) => this.finish({ role: 'assistant', text: picks.length ? 'Voici les événements proposés.' : 'Aucun événement recommandé.', picks }),
          error: response => this.fail(response, message),
        });
    } else {
      this.http.post<{ answer: string }>('/api/assistant/chat', { message })
        .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
          next: ({ answer }) => this.finish({ role: 'assistant', text: answer }),
          error: response => this.fail(response, message),
        });
    }
  }

  clear(): void {
    if (this.busy()) return;
    this.error.set('');
    this.busy.set(true);
    this.http.delete<void>('/api/assistant/conversation').pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => { this.messages.set([]); this.draft.set(''); this.busy.set(false); },
      error: response => this.fail(response),
    });
  }

  private finish(message: Message): void {
    this.messages.update(messages => [...messages, message]);
    this.busy.set(false);
  }

  private fail(response: HttpErrorResponse, retry?: string): void {
    if (retry !== undefined) {
      this.messages.update(messages => messages.slice(0, -1));
      this.draft.set(retry);
    }
    const detail = response.error?.detail;
    this.error.set(typeof detail === 'string' ? detail :
      response.status === 401 ? 'Votre session a expiré. Reconnectez-vous.' :
      response.status === 403 ? 'Accès refusé.' :
      response.status === 429 ? 'Trop de questions. Réessayez dans un instant.' :
      'Assistant indisponible. Réessayez plus tard.');
    this.busy.set(false);
  }
}
