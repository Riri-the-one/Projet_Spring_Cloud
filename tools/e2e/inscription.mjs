// Test du plan d'équipe : un nouveau client s'inscrit, réserve, puis coupe les alertes facultatives.
// Vrai navigateur (Edge) et vraie pile « ticketflow-reprise », sans simulation.
// Usage : cd tools/e2e ; npm install ; node inscription.mjs      (NAVIGATEUR=<chemin> pour un autre Chromium)
import { mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const APP = 'http://localhost:4200';
const GATEWAY = 'http://localhost:8080';
const TOKEN = 'http://localhost:8180/realms/ticketflow/protocol/openid-connect/token';
const out = fileURLToPath(new URL('../../docs/reprise-tp1-tp9/preuves/', import.meta.url));
mkdirSync(`${out}captures`, { recursive: true });
const run = Date.now().toString(36);
const client = `client-${run}`;
const lines = [];
const log = (text) => { lines.push(text); console.log(text); };
const expect = (value, message) => { if (!value) throw new Error(message); };
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
let failures = 0;
async function step(label, action) {
  if (failures) return log(`[--]    ${label} (non joué)`); // Chaque étape dépend de la précédente.
  try {
    const detail = await action();
    log(`[OK]    ${label}${detail ? ` -> ${detail}` : ''}`);
  } catch (error) {
    failures++;
    log(`[ECHEC] ${label} -> ${String(error.message).split('\n')[0]}`);
    await page.screenshot({ path: `${out}captures/inscription-echec.png` });
  }
}
async function api(method, path, token, body) {
  const response = await fetch(GATEWAY + path, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
  expect(response.ok, `${method} ${path} : ${response.status}`);
  return response.json();
}

// Préparation : un événement publié par karim.
const login = await fetch(TOKEN, {
  method: 'POST',
  body: new URLSearchParams({ client_id: 'ticketflow-cli', grant_type: 'password', username: 'karim', password: 'karim' }),
});
const karim = (await login.json()).access_token;
const event = await api('POST', '/api/events', karim, {
  title: `Concert inscription ${run}`, description: 'Parcours nouveau client', venue: 'Casablanca',
  startsAt: new Date(Date.now() + 30 * 86400000).toISOString(), price: 100, capacity: 10,
});
await api('POST', `/api/events/${event.id}/publish`, karim);

const browser = await chromium.launch(process.env.NAVIGATEUR
  ? { executablePath: process.env.NAVIGATEUR, args: ['--no-sandbox'] } : { channel: 'msedge' });
const context = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1.5, locale: 'fr-FR' });
const page = await context.newPage();
page.setDefaultTimeout(20000);
const shot = (name) => page.screenshot({ path: `${out}captures/${name}.png` });
let bearer = '';
page.on('request', (request) => {
  const header = request.headers().authorization;
  if (header && request.url().startsWith(GATEWAY)) bearer = header.slice(7);
});
const mine = () => api('GET', '/api/notifications/me', bearer);
const badge = () => page.locator('app-bell .badge').count();
/** Réserve une place ; rend le numéro de la réservation. */
async function reserve() {
  await page.goto(`${APP}/client/reservations/new?eventId=${event.id}`);
  await page.getByRole('button', { name: 'Réserver' }).click();
  const message = await page.getByText(/Réservation #\d+ créée/).innerText();
  return Number(message.match(/#(\d+)/)[1]);
}
const item = (id) => page.locator('.item', { hasText: `Réservation #${id}` });
async function until(read, seconds = 30) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(500)) if (await read()) return true;
  return false;
}

log(`Nouveau client, ${new Date().toISOString()}`);
await step("visiteur : « Créer un compte » ouvre l'inscription Keycloak", async () => {
  await page.goto(`${APP}/events`);
  await page.getByRole('button', { name: 'Créer un compte' }).click();
  await page.locator('#username').fill(client);
  await page.locator('#password').fill('Nouveau-client-2027!');
  await page.locator('#password-confirm').fill('Nouveau-client-2027!');
  await page.locator('#email').fill(`${client}@ticketflow.test`);
  await page.locator('#firstName').fill('Nadia');
  await page.locator('#lastName').fill('Nouvelle');
  await shot('20-inscription-keycloak');
  await page.locator('[type=submit]').click();
  await page.getByRole('button', { name: 'Se déconnecter' }).waitFor();
});
await step('le nouveau compte a le rôle CUSTOMER, et lui seul', async () => {
  const roles = await page.locator('header .role').allInnerTexts();
  expect(roles.join() === 'CUSTOMER', `rôles : ${roles}`);
  return client;
});
await step('profil client prérempli avec les données saisies à l’inscription', async () => {
  await page.goto(`${APP}/client/reservations/new?eventId=${event.id}`);
  const create = page.getByRole('button', { name: 'Créer mon profil' });
  await create.waitFor();
  expect(await page.locator('[name=email]').inputValue() === `${client}@ticketflow.test`, 'e-mail non prérempli');
  await create.click();
  await page.getByRole('button', { name: 'Réserver' }).waitFor();
});
await step('première réservation payée : confirmée et annoncée en direct', async () => {
  const id = await reserve();
  await item(id).getByRole('button', { name: 'Simuler un paiement réussi' }).click();
  await item(id).getByText('CONFIRMED').waitFor();
  expect(await until(badge), 'pas de pastille sur la cloche');
  return `réservation ${id}`;
});
await step('sans réglage, une annulation est notifiée', async () => {
  const id = await reserve();
  await item(id).getByRole('button', { name: 'Annuler' }).click();
  expect(await until(async () => (await mine()).some((n) => n.bookingId === id && n.kind === 'CANCELLATION' && n.status === 'SENT')), 'notification absente');
});
await step('profil : désabonnement des alertes facultatives en un clic', async () => {
  await page.goto(`${APP}/client/profile`);
  await page.getByRole('button', { name: /Me désabonner/ }).waitFor();
  await shot('21-preferences-actives');
  await page.getByRole('button', { name: /Me désabonner/ }).click();
  await page.getByText('Préférences enregistrées.').waitFor();
  await page.reload();
  const boxes = page.locator('app-notification-preferences input');
  await boxes.first().waitFor();
  expect(!(await boxes.nth(0).isChecked()) && !(await boxes.nth(1).isChecked()), 'choix non conservé');
  await shot('22-desabonne');
});
await step('désabonné : annulation sans message, confirmation gardée mais sans alerte en direct', async () => {
  const cancelled = await reserve();
  await item(cancelled).getByRole('button', { name: 'Annuler' }).click();
  await item(cancelled).getByText('CANCELLED').waitFor();
  const paid = await reserve();
  await item(paid).getByRole('button', { name: 'Simuler un paiement réussi' }).click();
  // La confirmation, publiée après l'annulation, prouve que celle-ci a eu le temps d'être traitée.
  expect(await until(async () => (await mine()).some((n) => n.bookingId === paid && n.kind === 'CONFIRMATION')), 'confirmation absente');
  await sleep(3000);
  expect(!(await mine()).some((n) => n.bookingId === cancelled), 'annulation notifiée malgré le désabonnement');
  expect(await badge() === 0, 'alerte en direct reçue malgré le désabonnement');
  await page.locator('app-bell button').click();
  await page.locator('app-bell .menu', { hasText: `n° ${paid}` }).waitFor();
  await shot('23-cloche-sans-alerte');
  return `annulée ${cancelled}, payée ${paid}`;
});
log(`\nBILAN : ${failures ? 'ECHEC' : 'tout est conforme'}`);
writeFileSync(`${out}inscription-preferences.txt`, lines.join('\n') + '\n');
await browser.close();
process.exit(failures ? 1 : 0);
