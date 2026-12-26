// Parcours réel de TicketFlow sur la pile « ticketflow-reprise » : aucune simulation, aucun mock.
// Usage : node tools/test-reprise.mjs [--panne] [fichier-de-preuve]
//   --panne : ajoute le TP5 (arrêt puis redémarrage d'Event Service, environ 1 min 30 de plus).
import { execFileSync, execFile } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { writeFileSync } from 'node:fs';

const GATEWAY = 'http://localhost:8080';
const KEYCLOAK = 'http://localhost:8180/realms/ticketflow';
const args = process.argv.slice(2);
const outage = args.includes('--panne');
const proof = args.find((arg) => !arg.startsWith('--'));
const lines = [];
let failures = 0;
let checks = 0;

const log = (text) => { lines.push(text); console.log(text); };
const section = (title) => log(`\n== ${title}`);
function check(label, actual, expected) {
  checks++;
  const ok = typeof expected === 'function' ? !!expected(actual) : actual === expected;
  if (!ok) failures++;
  const shown = typeof actual === 'string' && actual.length > 110 ? `${actual.slice(0, 110)}...` : JSON.stringify(actual);
  log(`${ok ? '[OK]   ' : '[ECHEC]'} ${label} -> ${shown}${ok || typeof expected === 'function' ? '' : ` (attendu ${JSON.stringify(expected)})`}`);
  return ok;
}
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
async function until(read, accept, seconds = 40) {
  const end = Date.now() + seconds * 1000;
  for (;;) {
    const value = await read();
    if (accept(value) || Date.now() > end) return value;
    await sleep(500);
  }
}
const docker = (...command) => execFileSync('docker', command, { encoding: 'utf8', stdio: ['pipe', 'pipe', 'ignore'] }).trim();
const container = (service) => `ticketflow-reprise-${service}-1`;
const sql = (domain, query) =>
  docker('exec', container('postgres'), 'psql', '-U', 'postgres', '-d', `ticketflow_${domain}`, '-Atc', query);

async function call(method, url, token, body, headers = {}) {
  const response = await fetch(url.startsWith('http') ? url : GATEWAY + url, {
    method,
    headers: { ...(token && { Authorization: `Bearer ${token}` }), ...(body && { 'Content-Type': 'application/json' }), ...headers },
    body: body && JSON.stringify(body),
  });
  const text = await response.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* réponse vide ou non JSON */ }
  return { status: response.status, json, headers: response.headers };
}
async function login(username) {
  const response = await fetch(`${KEYCLOAK}/protocol/openid-connect/token`, {
    method: 'POST',
    body: new URLSearchParams({ client_id: 'ticketflow-cli', grant_type: 'password', username, password: username }),
  });
  if (!response.ok) throw new Error(`Connexion ${username} refusée (${response.status})`);
  return (await response.json()).access_token;
}
const claims = (token) => JSON.parse(Buffer.from(token.split('.')[1], 'base64url'));
const eventBody = (title, capacity, startsAt = new Date(Date.now() + 30 * 86400000)) =>
  ({ title, description: 'Test de reprise', venue: 'Casablanca', startsAt: startsAt.toISOString(), price: 100, capacity });
async function publish(token, title, capacity, startsAt) {
  const created = await call('POST', '/api/events', token, eventBody(title, capacity, startsAt));
  await call('POST', `/api/events/${created.json.id}/publish`, token);
  return created.json.id;
}
const book = (token, eventId, quantity = 1, key = randomUUID()) =>
  call('POST', '/api/bookings', token, { eventId, quantity }, { 'Idempotency-Key': key });
const pay = (token, booking, success = true) =>
  call('POST', '/api/payments', token, { bookingId: booking.id, amount: booking.totalPrice, success });
const bookingStatus = async (token, id) => (await call('GET', `/api/bookings/${id}`, token)).json?.status;

const run = Date.now().toString(36);
log(`TicketFlow, parcours réel, ${new Date().toISOString()}`);
const [salma, youssef, karim, amina] = await Promise.all(['salma', 'youssef', 'karim', 'amina'].map(login));

section('TP1 a TP3 : gateway, Eureka, configuration');
const catalogue = await call('GET', '/api/events');
check('GET /api/events par la gateway', catalogue.status, 200);
check('En-tete X-Served-By', catalogue.headers.get('x-served-by'), 'api-gateway');
for (const [name, base] of [['par la gateway (8080)', GATEWAY], ['en direct (8081)', 'http://localhost:8081']]) {
  check(`GET /api/customers ${name}, amina`, (await call('GET', `${base}/api/customers`, amina)).status, 200);
}
const apps = (await call('GET', 'http://localhost:8761/eureka/apps', null, null, { Accept: 'application/json' })).json;
const names = apps.applications.application.map((app) => app.name).sort();
check('Services inscrits dans Eureka', names.join(','), (value) =>
  ['API-GATEWAY', 'BOOKING-SERVICE', 'CUSTOMER-SERVICE', 'EVENT-SERVICE', 'NOTIFICATION-SERVICE', 'PAYMENT-SERVICE', 'TICKET-SERVICE'].every((name) => value.includes(name)));
check('Config Server sert customer-service', (await call('GET', 'http://localhost:8888/customer-service/default')).json.propertySources[0].name, (name) => name.endsWith('customer-service.yml'));
check('Catalogue des routes ferme au public', (await call('GET', '/actuator/gateway/routes')).status, 401);

section('TP8 : roles, sur event-service directement (8082) puis par la gateway');
const EVENT = 'http://localhost:8082';
check('GET /api/events sans jeton', (await call('GET', `${EVENT}/api/events`)).status, 200);
check('POST /api/events sans jeton', (await call('POST', `${EVENT}/api/events`, null, eventBody('x', 1))).status, 401);
check('POST /api/events avec salma (CUSTOMER)', (await call('POST', `${EVENT}/api/events`, salma, eventBody('x', 1))).status, 403);
check('POST /api/events avec karim (ORGANIZER)', (await call('POST', `${EVENT}/api/events`, karim, eventBody(`Karim ${run}`, 5))).status, 201);
check('POST /api/events avec amina (ADMIN)', (await call('POST', `${EVENT}/api/events`, amina, eventBody(`Amina ${run}`, 5))).status, 201);
const token = claims(salma);
check('Jeton : issuer, audience, role', [token.iss, [].concat(token.aud).includes('ticketflow-api'), token.realm_access.roles.join()].join(' | '), `${KEYCLOAK} | true | CUSTOMER`);
const tampered = salma.split('.');
tampered[1] = Buffer.from(JSON.stringify({ ...token, realm_access: { roles: ['ADMIN'] } })).toString('base64url');
check('Jeton falsifie (role ADMIN ajoute a la main)', (await call('GET', '/api/customers', tampered.join('.'))).status, 401);

section('TP9 : contrats utilises par Angular');
const preflight = (origin) => fetch(`${GATEWAY}/api/bookings`, { method: 'OPTIONS',
  headers: { Origin: origin, 'Access-Control-Request-Method': 'POST', 'Access-Control-Request-Headers': 'authorization,content-type,idempotency-key' } });
const good = await preflight('http://localhost:4200');
check('CORS depuis http://localhost:4200', `${good.status} ${good.headers.get('access-control-allow-origin')}`, '200 http://localhost:4200');
const evil = await preflight('http://evil.example');
check('CORS depuis http://evil.example', `${evil.status} ${evil.headers.get('access-control-allow-origin')}`, '403 null');
const past = await call('POST', '/api/events', karim, eventBody('Hier', 5, new Date(Date.now() - 86400000)));
check('Date passee : 400 avec le champ fautif', `${past.status} ${past.json?.detail}`, (value) => value.startsWith('400 startsAt : '));

// Profils clients : créés au premier passage, réutilisés ensuite.
for (const [bearer, firstName] of [[salma, 'Salma'], [youssef, 'Youssef']]) {
  if ((await call('GET', '/api/customers/me', bearer)).status === 404) {
    await call('POST', '/api/customers', bearer, { firstName, lastName: 'Test', email: `${firstName.toLowerCase()}@ticketflow.test` });
  }
}

// Expiration réelle : lancée tout de suite, vérifiée à la fin (la réservation expire au début de l'événement).
const soon = new Date(Date.now() + 45000);
const soonEvent = await publish(karim, `Expiration ${run}`, 2, soon);
const expiring = (await book(salma, soonEvent)).json;
const activeHolds = () => sql('event', `select count(*) from event_seat_holds where event_id=${soonEvent} and status='ACTIVE'`);
const heldBefore = activeHolds();

section('Parcours complet : evenement, reservation, paiement, billets, notification en direct');
const abort = new AbortController();
const received = [];
const stream = await fetch(`${GATEWAY}/api/notifications/stream`, { headers: { Authorization: `Bearer ${salma}` }, signal: abort.signal });
check('Flux SSE par la gateway', `${stream.status} ${stream.headers.get('content-type')}`, (value) => value.startsWith('200 text/event-stream'));
(async () => { try { for await (const chunk of stream.body) received.push(Buffer.from(chunk).toString()); } catch { /* fermé à la fin */ } })();
const eventId = await publish(karim, `Concert ${run}`, 10);
const key = randomUUID();
const first = await book(salma, eventId, 2, key);
const booking = first.json;
check('Reservation de 2 places par salma', `${first.status} ${booking.status} ${booking.totalPrice}`, '201 PENDING 200');
check('Meme Idempotency-Key : meme reservation', (await book(salma, eventId, 2, key)).json.id, booking.id);
check('Montant falsifie refuse', (await call('POST', '/api/payments', salma, { bookingId: booking.id, amount: 1, success: true })).status, 400);
check('youssef ne paie pas la reservation de salma', (await pay(youssef, booking)).status, 403);
const paid = await pay(salma, booking);
check('Paiement simule accepte', paid.status, 200);
check('Reservation confirmee par Kafka', await until(() => bookingStatus(salma, booking.id), (value) => value === 'CONFIRMED'), 'CONFIRMED');
const tickets = async (id = booking.id) => (await call('GET', `/api/tickets/bookings/${id}`, salma)).json?.length ?? 0;
check('Billets emis', await until(tickets, (count) => count > 0), 2);
const notes = async (id) => ((await call('GET', '/api/notifications/me', salma)).json ?? []).filter((note) => note.bookingId === id).map((note) => note.kind);
check('Notification dans la liste', (await until(() => notes(booking.id), (kinds) => kinds.length > 0)).join(), 'CONFIRMATION');
await until(() => received.join(''), (text) => text.includes(`"bookingId":${booking.id}`), 10);
check('Notification poussee en direct, sans rechargement', received.join('').includes('event:notification') && received.join('').includes(`"bookingId":${booking.id}`), true);
check("karim voit la reservation recue", (await call('GET', '/api/bookings/organizer', karim)).json.some((item) => item.id === booking.id), true);

section('Droits sur les reservations (TP8, pour aller plus loin)');
const other = (await book(salma, eventId)).json;
check('POST /api/bookings sans jeton', (await book(null, eventId)).status, 401);
check('youssef lit la reservation de salma', (await call('GET', `/api/bookings/${other.id}`, youssef)).status, 403);
check('youssef annule la reservation de salma', (await call('POST', `/api/bookings/${other.id}/cancel`, youssef)).status, 403);
check('karim (ORGANIZER) ne reserve pas', (await book(karim, eventId)).status, 403);
check('amina voit les reservations de tous', (await call('GET', '/api/bookings', amina)).json.some((item) => item.id === other.id), true);
check('salma annule la sienne', (await call('POST', `/api/bookings/${other.id}/cancel`, salma)).status, 200);
check('Annulation notifiee', (await until(() => notes(other.id), (kinds) => kinds.length > 0)).join(), 'CANCELLATION');
check("salma ne voit pas l'espace organisateur", (await call('GET', '/api/events/mine', salma)).status, 403);
check('amina voit le nom des organisateurs', (await call('GET', '/api/events/mine', amina)).json.find((item) => item.id === eventId)?.organizer, 'karim');

section('Places : dernier siege, paiement refuse, concurrence');
const single = await publish(karim, `Une place ${run}`, 1);
const held = (await book(salma, single)).json;
check('Complet pour youssef', (await book(youssef, single)).status, 409);
check('Paiement refuse', `${(await pay(salma, held, false)).status}`, '200');
check('Reservation annulee par Kafka', await until(() => bookingStatus(salma, held.id), (value) => value === 'CANCELLED'), 'CANCELLED');
const retry = await until(() => book(youssef, single), (response) => response.status === 201, 20);
check('Place liberee : youssef reserve', retry.status, 201);
await sleep(3000);
check('Refus : une seule notification, aucun billet', `${(await notes(held.id)).join()} / ${await tickets(held.id)}`, 'FAILURE / 0');
const rush = await publish(karim, `Concurrence ${run}`, 3);
const results = await Promise.all(Array.from({ length: 8 }, (_, index) => book(index % 2 ? salma : youssef, rush)));
check('8 demandes simultanees pour 3 places', results.map((result) => result.status).sort().join(), '201,201,201,409,409,409,409,409');

section('Rejeu des evenements Kafka (memes messages publies une deuxieme fois)');
const kafka = (script, input) => execFileSync('docker', ['exec', '-i', '-e', 'KAFKA_HEAP_OPTS=-Xms32m -Xmx128m', container('kafka'), 'bash', '-c', script], { input, encoding: 'utf8', stdio: ['pipe', 'pipe', 'ignore'] });
const consumerCount = () => sql('ticket', `select count(*) from tickets where booking_id=${booking.id}`);
const before = `${await tickets()} billets, ${(await notes(booking.id)).length} notification`;
const replayed = ['payment', 'booking'].map((domain) => {
  const topic = `ticketflow.${domain}.events.v1`;
  const all = kafka(`/opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic ${topic} --from-beginning --timeout-ms 5000 --formatter-property print.key=true --formatter-property key.separator='|'`);
  const mine = all.split('\n').filter((line) => new RegExp(`"bookingId":"?${booking.id}\\b`).test(line));
  if (mine.length) kafka(`/opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic ${topic} --reader-property parse.key=true --reader-property key.separator='|'`, mine.join('\n') + '\n');
  return mine.length;
});
check('Messages rejoues (paiement, reservation)', replayed.join(), (value) => value.split(',').every((count) => Number(count) > 0));
await sleep(6000);
check('Rien en double apres le rejeu', `${await tickets()} billets, ${(await notes(booking.id)).length} notification`, before);
check('Billets dans PostgreSQL', consumerCount(), '2');
check('Statut inchange', await bookingStatus(salma, booking.id), 'CONFIRMED');
const second = await pay(salma, booking);
check('Deuxieme paiement : meme paiement renvoye', second.json?.id, paid.json.id);

section('Expiration reelle d une reservation non payee');
check('Expire au plus tard au debut de l evenement', new Date(expiring.expiresAt).getTime() <= soon.getTime() + 1, true);
check('Statut EXPIRED', await until(() => bookingStatus(salma, expiring.id), (value) => value === 'EXPIRED', 90), 'EXPIRED');
check('Places rendues a Event (retenues actives)', `${heldBefore} puis ${await until(async () => activeHolds(), (count) => count === '0', 20)}`, '1 puis 0');
check('Paiement tardif refuse', (await pay(salma, expiring)).status, 409);
abort.abort();

if (outage) {
  section('TP5 : Event Service arrete, circuit breaker');
  docker('stop', '-t', '5', container('event-service'));
  const calls = [];
  for (let index = 0; index < 14; index++) {
    const start = performance.now();
    const { status } = await book(salma, eventId);
    calls.push({ status, ms: Math.round(performance.now() - start) });
  }
  log(`        appels : ${calls.map((item) => `${item.status} en ${item.ms} ms`).join(', ')}`);
  check('Event arrete : toujours 503, jamais 500', [...new Set(calls.map((item) => item.status))].join(), '503');
  check('Circuit ouvert : les derniers refus sont rapides', Math.max(...calls.slice(-3).map((item) => item.ms)), (ms) => ms < 500);
  docker('start', container('event-service'));
  const back = await until(() => book(salma, eventId), (response) => response.status === 201, 120);
  check('Event redemarre : le circuit se referme', back.status, 201);
}

log(`\nBILAN : ${checks} verifications, ${failures} echec(s)`);
if (proof) writeFileSync(proof, lines.join('\n') + '\n');
process.exit(failures ? 1 : 0);
