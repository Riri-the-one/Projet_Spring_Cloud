import { Component, computed, ElementRef, Injectable, inject, input, OnInit, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, shareReplay } from 'rxjs';
import QRCode from 'qrcode';

export interface Ticket {
  id: string;
  bookingId: number;
  eventId: number;
  seatIndex: number;
  status: string;
  validUntil: string;
  controlCode: string;
}

interface EventInfo { venue: string; startsAt: string }
interface Order { eventTitle: string; unitPrice: number; quantity: number }

// Une requête par événement, même pour une réservation de plusieurs places.
@Injectable()
export class TicketEvents {
  private readonly http = inject(HttpClient);
  private readonly events = new Map<number, Observable<EventInfo>>();

  get(id: number): Observable<EventInfo> {
    const existing = this.events.get(id);
    if (existing) return existing;
    const event = this.http.get<EventInfo>('/api/events/' + id).pipe(shareReplay(1));
    this.events.set(id, event);
    return event;
  }
}

@Component({
  selector: 'app-ticket-pass',
  templateUrl: './ticket-pass.html',
  styleUrl: './ticket-pass.css',
})
export class TicketPass implements OnInit {
  readonly ticket = input.required<Ticket>();
  readonly holder = input.required<string>();
  readonly booking = input<Order>();
  readonly event = signal<EventInfo | null>(null);
  readonly error = signal('');
  private readonly events = inject(TicketEvents);

  ngOnInit(): void {
    this.events.get(this.ticket().eventId)
      .subscribe({ next: event => this.event.set(event), error: () => this.event.set(null) });
  }

  readonly title = computed(() => this.booking()?.eventTitle || 'Événement #' + this.ticket().eventId);
  readonly fields = computed(() => {
    const t = this.ticket(), b = this.booking(), e = this.event();
    const date = new Intl.DateTimeFormat('fr-FR', {
      dateStyle: 'long', timeStyle: 'short', timeZone: 'Africa/Casablanca'
    });
    return [
      ['Titulaire', this.holder()],
      [e ? 'Date et heure du Maroc' : 'Valable jusqu’au (Maroc)', date.format(new Date(e?.startsAt || t.validUntil))],
      ['Lieu', e?.venue || 'Consulter le catalogue'],
      ['Billet', b ? t.seatIndex + ' / ' + b.quantity + '  ·  ' + b.unitPrice.toFixed(2) + ' MAD' : '#' + t.seatIndex],
    ];
  });

  readonly qr = computed(() => {
    const { id, status, controlCode, validUntil } = this.ticket();
    if (status !== 'ISSUED' || !controlCode || Date.parse(validUntil) <= Date.now()) return '';
    const matrix = QRCode.create(JSON.stringify({ id, controlCode }), { errorCorrectionLevel: 'M' }).modules;
    const canvas = document.createElement('canvas');
    const step = 10;
    canvas.width = canvas.height = (matrix.size + 8) * step;
    const ctx = canvas.getContext('2d')!;
    ctx.fillStyle = 'white';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = '#130e23';
    for (let y = 0; y < matrix.size; y++) {
      for (let x = 0; x < matrix.size; x++) {
        if (matrix.get(y, x)) ctx.fillRect((x + 4) * step, (y + 4) * step, step, step);
      }
    }
    return canvas.toDataURL();
  });

  async download(): Promise<void> {
    this.error.set('');
    try {
      const { jsPDF } = await import('jspdf');
      const t = this.ticket();
      if (!this.qr() || Date.parse(t.validUntil) <= Date.now()) {
        this.error.set('Billet indisponible. Actualisez vos commandes.');
        return;
      }
      // Le canevas conserve les noms et titres multilingues dans le PDF.
      const canvas = document.createElement('canvas');
      canvas.width = 1320;
      canvas.height = 2160;
      const ctx = canvas.getContext('2d')!;
      ctx.scale(3, 3);
      ctx.fillStyle = '#faf8ff';
      ctx.fillRect(0, 0, 440, 720);
      ctx.fillStyle = '#291654';
      ctx.fillRect(0, 0, 440, 140);
      function line(text: string, y: number, size: number, color: string, weight = 500) {
        ctx.fillStyle = color;
        ctx.font = weight + ' ' + size + 'px system-ui';
        ctx.fillText(text, 26, y, 388);
      }
      line('TicketFlow     /     BILLET ÉLECTRONIQUE', 35, 14, '#ded0ff', 700);
      line(this.title(), 83, 26, 'white', 750);
      line('Réservation #' + t.bookingId, 116, 15, '#ded0ff');
      this.fields().forEach(([label, value], i) => {
        line(label.toUpperCase(), 168 + i * 58, 11, '#614896', 700);
        line(value, 192 + i * 58, 17, '#23173c', 600);
      });
      ctx.setLineDash([5, 5]);
      ctx.strokeStyle = '#ad99cb';
      ctx.strokeRect(0, 390, 440, 340);
      const image = new Image();
      image.src = this.qr();
      await image.decode();
      ctx.imageSmoothingEnabled = false;
      ctx.drawImage(image, 110, 404, 220, 220);
      ctx.textAlign = 'center';
      ctx.fillStyle = '#23173c';
      ctx.font = '12px monospace';
      ctx.fillText(t.id, 649, 220);
      ctx.font = '14px system-ui';
      ctx.fillText('À présenter à l’entrée • Ne pas partager', 685, 220);
      const pdf = new jsPDF({unit: 'pt', format: [440, 720], compress: true});
      pdf.addImage(canvas.toDataURL(), 'PNG', 0, 0, 440, 720);
      pdf.save('TicketFlow-' + t.id + '.pdf');
    } catch {
      this.error.set('Téléchargement impossible. Réessayez ou utilisez Imprimer.');
    }
  }

  private readonly host = inject(ElementRef<HTMLElement>);

  print(): void {
    const classes = this.host.nativeElement.classList;
    classes.add('printing');
    window.addEventListener('afterprint', () => classes.remove('printing'), { once: true });
    window.print();
  }
}
