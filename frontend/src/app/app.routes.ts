import { CustomerSpace } from './features/customer/customer-space/customer-space';
import { inject } from "@angular/core";
import { Router, Routes } from '@angular/router';
import { EventCatalog } from './features/events/event-catalog/event-catalog';
import { EventDetail } from './features/events/event-detail/event-detail';
import { authGuard, roleGuard } from './core/auth/guards';
import { Forbidden } from './core/layout/forbidden';
import { OrganizerConsole } from './features/events/organizer-console/organizer-console';

const customerOnly = [authGuard, roleGuard('CUSTOMER')];
const organizerOnly = [authGuard, roleGuard('ORGANIZER', 'ADMIN')];

export const routes: Routes = [
  {
    path: 'customer', pathMatch: 'full',
    redirectTo: ({ queryParams }) => inject(Router).createUrlTree(
      [queryParams['eventId'] ? '/client/reservations/new' : '/client/reservations'], { queryParams }
    ),
  },
  { path: 'client/reservations/new', component: CustomerSpace, canActivate: customerOnly, data: { page: 'new' }, title: 'TicketFlow – Nouvelle réservation' },
  { path: 'client/reservations', component: CustomerSpace, canActivate: customerOnly, data: { page: 'orders' }, title: 'TicketFlow – Mes réservations' },
  { path: 'client/tickets', component: CustomerSpace, canActivate: customerOnly, data: { page: 'tickets' }, title: 'TicketFlow – Mes billets' },
  { path: 'client/profile', component: CustomerSpace, canActivate: customerOnly, data: { page: 'profile' }, title: 'TicketFlow – Mon profil' },
  { path: '', redirectTo: 'events', pathMatch: 'full' },
  { path: 'events', component: EventCatalog, title: 'TicketFlow – Événements' },
  { path: 'assistant', loadComponent: () => import('./features/assistant/assistant-chat').then(m => m.AssistantChat),
    canActivate: [authGuard, roleGuard('CUSTOMER', 'ORGANIZER', 'ADMIN')], title: 'TicketFlow – Assistant' },
  { path: 'events/:id', component: EventDetail, title: 'TicketFlow – Événement' },
  {
    path: 'organizer/events',
    component: OrganizerConsole, title: 'TicketFlow – Espace organisateur',
    canActivate: organizerOnly,
  },
  // Adresses utilisées par l'énoncé du TP9.
  { path: 'organizer', pathMatch: 'full', redirectTo: 'organizer/events' },
  { path: 'my-bookings', pathMatch: 'full', redirectTo: 'client/reservations' },
  { path: 'forbidden', component: Forbidden, title: 'TicketFlow – Accès refusé' },
  { path: '**', redirectTo: 'events' },
];
