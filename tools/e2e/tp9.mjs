// TP9 dans un vrai navigateur (Edge, sans fenêtre) contre la pile « ticketflow-reprise ».
// Usage : cd tools/e2e ; npm install ; node tp9.mjs [--renouvellement]
//   --renouvellement : observe le refresh_token. Le jeton doit d'abord être réduit à 1 min (voir le guide).
import { mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const APP = 'http://localhost:4200';
const out = fileURLToPath(new URL('../../docs/reprise-tp1-tp9/preuves/', import.meta.url));
mkdirSync(`${out}captures`, { recursive: true });
const lines = [];
let failures = 0;
const log = (text) => { lines.push(text); console.log(text); };
async function step(label, action) {
  try {
    const detail = await action();
    log(`[OK]    ${label}${detail ? ` -> ${detail}` : ''}`);
  } catch (error) {
    failures++;
    log(`[ECHEC] ${label} -> ${String(error.message).split('\n')[0]}`);
  }
}
const expect = (value, message) => { if (!value) throw new Error(message); };

const browser = await chromium.launch({ channel: 'msedge', headless: true });
/** Une session privée par utilisateur, avec le journal des requêtes. */
async function session() {
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 }, deviceScaleFactor: 1.5, locale: 'fr-FR' });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  const requests = [];
  page.on('request', (request) => requests.push(request));
  return { page, requests, shot: (name) => page.screenshot({ path: `${out}captures/${name}.png` }) };
}
async function signIn(page, username) {
  await page.locator('#username').fill(username);
  await page.locator('#password').fill(username);
  await page.locator('#kc-login').click();
  await page.getByRole('button', { name: 'Se déconnecter' }).waitFor();
}
const header = (page) => page.locator('header.site-header').innerText();
const run = Date.now().toString(36);
const title = `Concert navigateur ${run}`;

log(`TP9 dans Edge, ${new Date().toISOString()}`);

const karim = await session();
await step('karim : /organizer redirige vers Keycloak avec PKCE S256', async () => {
  await karim.page.goto(`${APP}/organizer`);
  await karim.page.locator('#username').waitFor();
  const url = new URL(karim.requests.find((request) => request.url().includes('/protocol/openid-connect/auth')).url());
  expect(url.searchParams.get('code_challenge_method') === 'S256', 'PKCE S256 absent');
  expect(url.searchParams.get('response_type') === 'code', 'flux code absent');
  await karim.shot('01-connexion-keycloak');
  return `client_id=${url.searchParams.get('client_id')}`;
});
await step("karim : retour sur la page demandée, rôle ORGANIZER visible", async () => {
  await signIn(karim.page, 'karim');
  await karim.page.waitForURL('**/organizer/events');
  const text = await header(karim.page);
  expect(text.includes('ORGANIZER') && !text.includes('Mes réservations'), text);
});
const localDate = (ms) => new Date(Date.now() + ms - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16);
async function fillEvent(page, startsAt) {
  await page.locator('[name=title]').fill(title);
  await page.locator('[name=venue]').fill('Casablanca');
  await page.locator('[name=startsAt]').fill(startsAt);
  await page.locator('[name=price]').fill('120');
  await page.locator('[name=capacity]').fill('20');
  await page.locator('form button[type=submit]').click();
}
await step('karim : date passée, le détail du serveur est affiché', async () => {
  await fillEvent(karim.page, localDate(-86400000));
  await karim.page.getByText('startsAt :').scrollIntoViewIfNeeded();
  await karim.shot('02-date-passee-400');
});
await step('karim : crée puis publie un événement', async () => {
  await fillEvent(karim.page, localDate(20 * 86400000));
  const card = karim.page.locator('.owned-card', { hasText: title });
  await card.getByRole('button', { name: /Publier/ }).click();
  await karim.page.locator('.owned-card', { hasText: title }).locator('[data-status=PUBLISHED]').waitFor();
});

const salma = await session();
await step('Visiteur : catalogue public sans jeton', async () => {
  await salma.page.goto(APP);
  await salma.page.getByText(title).first().waitFor();
  const request = salma.requests.find((item) => item.url().includes('/api/events'));
  expect(request.url().startsWith('http://localhost:8080/'), request.url());
  expect(!(await request.allHeaders()).authorization, 'jeton inattendu');
  await salma.shot('03-catalogue-visiteur');
});
await step('salma : /my-bookings, connexion, puis retour sur Mes réservations', async () => {
  await salma.page.goto(`${APP}/my-bookings`);
  await signIn(salma.page, 'salma');
  await salma.page.waitForURL('**/client/reservations');
  const text = await header(salma.page);
  expect(text.includes('salma') && text.includes('CUSTOMER') && !text.includes('Espace organisateur'), text);
  // Base neuve : le profil se crée dans « Mon profil » ; les réservations montrent une liste vide.
  await salma.page.goto(`${APP}/client/profile`);
  await salma.page.getByText(/Créer mon profil client|Mes notifications/).waitFor();
  if (await salma.page.getByText('Créer mon profil client').isVisible()) {
    await salma.page.locator('[name=firstName]').fill('Salma');
    await salma.page.locator('[name=lastName]').fill('Test');
    await salma.page.locator('[name=email]').fill('salma@ticketflow.test');
    await salma.page.getByRole('button', { name: 'Créer mon profil' }).click();
    await salma.page.getByText('Mes notifications').waitFor();
  }
});
await step("salma : l'espace organisateur est refusé", async () => {
  await salma.page.goto(`${APP}/organizer/events`);
  await salma.page.waitForURL('**/forbidden');
  await salma.page.getByText('Accès refusé').waitFor();
  await salma.shot('04-acces-refuse');
});
await step('salma : réserve depuis le catalogue, avec le jeton', async () => {
  await salma.page.goto(APP);
  await salma.page.getByText(title).first().click();
  await salma.page.getByRole('link', { name: 'Réserver des places' }).click();
  await salma.page.getByRole('button', { name: 'Réserver', exact: true }).click();
  await salma.page.getByRole('button', { name: 'Simuler un paiement réussi' }).first().waitFor();
  const request = salma.requests.find((item) => item.method() === 'POST' && item.url().endsWith('/api/bookings'));
  expect((await request.allHeaders()).authorization?.startsWith('Bearer '), 'jeton absent');
});
await step('salma : paiement, la cloche s’allume sans recharger la page', async () => {
  await salma.page.getByRole('button', { name: 'Simuler un paiement réussi' }).first().click();
  await salma.page.locator('app-bell .badge').waitFor();
  await salma.shot('05-cloche');
  await salma.page.locator('app-bell button').click();
  await salma.page.locator('app-bell .menu').getByText('Réservation confirmée').first().waitFor();
  await salma.shot('06-cloche-ouverte');
});
await step('salma : billet avec QR code', async () => {
  await salma.page.locator('nav').getByRole('link', { name: 'Mes billets' }).click();
  await salma.page.locator('app-ticket-pass').first().waitFor();
  await salma.shot('07-billets');
});
await step('karim : voit la réservation de salma', async () => {
  await karim.page.getByRole('button', { name: 'Actualiser' }).last().click();
  await karim.page.locator('table tr', { hasText: title }).getByText('Confirmée').waitFor();
  await karim.page.locator('table').scrollIntoViewIfNeeded();
  await karim.shot('08-organisateur-reservations');
});
const amina = await session();
await step('amina : tous les événements, avec le nom de l’organisateur', async () => {
  await amina.page.goto(`${APP}/organizer/events`);
  await signIn(amina.page, 'amina');
  await amina.page.locator('.owned-card', { hasText: title }).getByText('Organisateur : karim').waitFor();
  expect((await header(amina.page)).includes('ADMIN'), 'rôle ADMIN absent');
  await amina.shot('09-administratrice');
});
if (process.argv.includes('--renouvellement')) {
  await step('Renouvellement silencieux : appel /token avec grant_type=refresh_token', async () => {
    const context = await session();
    await context.page.goto(`${APP}/client/reservations`);
    await signIn(context.page, 'youssef');
    const request = await context.page.waitForRequest(
      (item) => item.url().endsWith('/token') && item.postData()?.includes('grant_type=refresh_token'), { timeout: 70000 });
    expect((await request.response()).status() === 200, 'renouvellement refusé');
    expect((await header(context.page)).includes('youssef'), 'session perdue');
  });
}
await step('salma : déconnexion, flux coupé, puis mot de passe redemandé', async () => {
  const cancelled = salma.page.waitForEvent('requestfailed', (request) => request.url().includes('/stream'));
  await salma.page.getByRole('button', { name: 'Se déconnecter' }).click();
  await cancelled;
  await salma.page.getByRole('button', { name: 'S’identifier' }).waitFor();
  expect(salma.requests.some((request) => request.url().includes('/openid-connect/logout')), 'end_session absent');
  await salma.page.getByRole('button', { name: 'S’identifier' }).click();
  await salma.page.locator('#password').waitFor();
});
await step('salma se déconnecte, youssef prend sa place', async () => {
  await signIn(salma.page, 'youssef');
  expect((await header(salma.page)).includes('youssef'), 'mauvais compte');
  await salma.page.locator('nav').getByRole('link', { name: 'Mes réservations' }).click();
  await salma.page.waitForLoadState('networkidle').catch(() => {});
  expect(!(await salma.page.locator('main').innerText()).includes(title), 'youssef voit la réservation de salma');
});
await browser.close();
log(`BILAN TP9 navigateur : ${failures} echec(s)`);
writeFileSync(`${out}tp9-navigateur.txt`, lines.join('\n') + '\n');
process.exit(failures ? 1 : 0);
