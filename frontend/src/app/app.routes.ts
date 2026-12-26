import { CustomerSpace } from './features/customer/customer-space/customer-space';
import { inject } from "@angular/core";
import { Router, Routes } from '@angular/router';
import { EventCatalog } from './features/events/event-catalog/event-catalog';
import { EventDetail } from './features/events/event-detail/event-detail';
import { organizerGuard } from './core/auth/organizer.guard';
import { OrganizerConsole } from './features/events/organizer-console/organizer-console';

export const routes: Routes = [
  {
    path: 'customer', pathMatch: 'full',
    redirectTo: ({ queryParams }) => inject(Router).createUrlTree(
      [queryParams['eventId'] ? '/client/reservations/new' : '/client/reservations'], { queryParams }
    ),
  },
  { path: 'client/reservations/new', component: CustomerSpace, data: { page: 'new' }, title: 'TicketFlow – Nouvelle réservation' },
  { path: 'client/reservations', component: CustomerSpace, data: { page: 'orders' }, title: 'TicketFlow – Mes réservations' },
  { path: 'client/tickets', component: CustomerSpace, data: { page: 'tickets' }, title: 'TicketFlow – Mes billets' },
  { path: 'client/profile', component: CustomerSpace, data: { page: 'profile' }, title: 'TicketFlow – Mon profil' },
  { path: '', redirectTo: 'events', pathMatch: 'full' },
  { path: 'events', component: EventCatalog, title: 'TicketFlow – Événements' },
  { path: 'events/:id', component: EventDetail, title: 'TicketFlow – Événement' },
  {
    path: 'organizer/events',
    component: OrganizerConsole, title: 'TicketFlow – Espace organisateur',
    canActivate: [organizerGuard],
  },
];
