// Démo locale uniquement. Crée deux réservations et simule deux paiements.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { setTimeout as pause } from 'node:timers/promises';

const eventId = Number(process.env.EVENT_ID);
const token = process.env.CUSTOMER_TOKEN;
assert(token && Number.isSafeInteger(eventId) && eventId > 0, 'CUSTOMER_TOKEN et EVENT_ID requis');

async function request(path, data, key) {
  const service = path.split('/')[1].toUpperCase();
  const base = process.env[service + '_URL'] || 'http://localhost:8080';
  const headers = { Authorization: 'Bearer ' + token };
  if (key) headers['Idempotency-Key'] = key;
  if (data) headers['Content-Type'] = 'application/json';
  const response = await fetch(base + '/api' + path, {
    method: data ? 'POST' : 'GET', headers, body: JSON.stringify(data),
    signal: AbortSignal.timeout(15000)
  });
  assert(response.ok, path + ' HTTP ' + response.status);
  return response.json();
}

async function waitFor(read, ready, label) {
  for (let i = 0; i < 45; i++) {
    const value = await read();
    if (ready(value)) return;
    await pause(1000);
  }
  assert.fail('Délai dépassé pour ' + label);
}

for (const success of [true, false]) {
  const key = randomUUID();
  const reserve = () => request('/bookings', { eventId, quantity: 1 }, key);
  const [booking, replay] = await Promise.all([reserve(), reserve()]);
  assert.equal(booking.id, replay.id);
  assert.equal(booking.status, 'PENDING');
  const pay = () => request('/payments', {
    bookingId: booking.id, amount: booking.totalPrice, success
  });
  const [payment, duplicate] = await Promise.all([pay(), pay()]);
  assert.equal(payment.id, duplicate.id);
  assert.equal(payment.status, success ? 'SUCCEEDED' : 'FAILED');
  const status = success ? 'CONFIRMED' : 'CANCELLED';
  await waitFor(() => request('/bookings/' + booking.id), b => b.status === status, status);
  const tickets = async () => (await request('/tickets/me')).filter(t => t.bookingId === booking.id);
  if (success) await waitFor(tickets, list => list.length > 0, 'billet');
  assert.equal((await tickets()).length, success ? 1 : 0);
  console.log('OK réservation', booking.id, status);
}
