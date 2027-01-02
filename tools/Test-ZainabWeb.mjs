// Plateforme fusionnée par défaut. Seul le mode h2 lance des JVM et réécrit les URL.
import { spawn, execFileSync } from 'node:child_process';
import { createReadStream, mkdirSync, existsSync, openSync, closeSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { resolve, sep, extname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { setTimeout as sleep } from 'node:timers/promises';
import assert from 'node:assert/strict';

const root = resolve(process.argv[2] || '.');
const mode = process.argv[3];
assert.ok(mode === '--interactive' || mode === '--check', 'Mode attendu : --interactive ou --check');
const interactive = mode === '--interactive';
const isolated = process.argv[4] === 'h2';
const captures = process.argv[5];
const chatUrl = 'http://localhost:4200/assistant';
const web = resolve(root, 'frontend/dist/ticketflow-web/browser');
const { chromium } = createRequire(resolve(root, 'tools/e2e/package.json'))('playwright-core');
const issuer = 'http://localhost:8180/realms/ticketflow';
const seed = new URL('zainab-data.sql', import.meta.url);
const javaHome = isolated && execFileSync('cmd.exe', ['/d','/c','java -XshowSettings:properties -version 2>&1'],
  { windowsHide: true, encoding: 'utf8' }).match(/^\s*java\.home = (.+)$/m)?.[1].trim();
assert.ok(!isolated || javaHome && existsSync(fileURLToPath(seed)) && existsSync(resolve(web, 'index.html')), 'Vérifier JDK, données et build Angular');
const services = [];
const loopback = '127.0.0.1';
const url = port => 'http://' + loopback + ':' + port;

async function listen(server) {
  return new Promise((ok, fail) => {
    server.once('error', fail);
    server.listen(0, loopback, () => ok(server.address().port));
  });
}
async function ports() {
  const sockets = [createServer(), createServer(), createServer()];
  try { return await Promise.all(sockets.map(listen)); }
  finally { sockets.forEach(s => s.close()); }
}
function launch(name, port, args) {
  const target = resolve(root, 'services', name, 'target');
  const log = openSync(resolve(target, 'web-demo.log'), 'w');
  try {
    const child = spawn(resolve(javaHome,'bin/java.exe'), [
      '-Xmx224m', '-XX:TieredStopAtLevel=1', '-XX:ActiveProcessorCount=2',
      '-jar', resolve(target, name + '-0.0.1-SNAPSHOT.jar'),
      '--server.address=' + loopback, '--server.port=' + port,
      '--spring.cloud.config.enabled=false', '--eureka.client.enabled=false',
      '--spring.security.oauth2.resourceserver.jwt.issuer-uri=' + issuer,
      '--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=' + issuer + '/protocol/openid-connect/certs',
      ...args,
    ], { windowsHide: true, stdio: ['ignore', log, log], cwd: root,
      env: { SystemRoot: process.env.SystemRoot, TEMP: process.env.TEMP, TMP: process.env.TMP,
        AI_PROVIDER: 'ollama', OLLAMA_URL: 'http://localhost:11434',
        OLLAMA_MODEL: process.env.OLLAMA_MODEL || 'llama3.2:latest' } });
    services.push(child);
  } finally { closeSync(log); }
}
async function ready(address) {
  for (let i = 0; i < 100; i++) {
    if (services.some(c => c.exitCode !== null)) throw Error('JVM');
    if (await fetch(address, { signal: AbortSignal.timeout(2000) }).then(r => r.ok).catch(() => false)) return;
    await sleep(1000);
  }
  throw Error('Délai de démarrage');
}

// Conserver l’origine de redirection OIDC enregistrée, dans ce navigateur uniquement.
const ui = createServer((req, res) => {
  const p = resolve(web, '.' + new URL(req.url, 'http://localhost').pathname);
  const file = p.startsWith(web + sep) && existsSync(p) && statSync(p).isFile() ? p : resolve(web,'index.html');
  const types = { '.js':'application/javascript', '.html':'text/html', '.css':'text/css', '.jpg':'image/jpeg' };
  res.setHeader('Content-Type', types[extname(file)] || 'application/octet-stream');
  createReadStream(file).on('error', () => res.destroy()).pipe(res);
});
let browser;
const stop = () => {
  ui.close();
  for (const child of services) if (child.exitCode === null && !child.killed) child.kill();
};
process.once('SIGINT', () => { stop(); process.exit(130); });
try {
  let gateway = 8080, front;
  if (isolated) {
    front = await listen(ui);
    let event, assistant;
    [gateway, event, assistant] = await ports();
    launch('event-service', event, [
      '--spring.datasource.url=jdbc:h2:mem:zainab', '--spring.datasource.username=sa', '--spring.datasource.password=',
      '--spring.jpa.hibernate.ddl-auto=create-drop', '--spring.flyway.enabled=false',
      '--spring.jpa.defer-datasource-initialization=true', '--spring.sql.init.mode=always',
      '--spring.sql.init.schema-locations=classpath:db/migration/V2__create_event_seat_holds.sql',
      '--spring.sql.init.data-locations=' + seed.href, '--spring.security.oauth2.resourceserver.jwt.audiences=ticketflow-api',
    ]);
    launch('ai-assistant-service', assistant, ['--ticketflow.assistant.gateway-url=' + url(gateway), '--assistant.memory.url=jdbc:h2:mem:webdemo', '--booking.service.url=http://127.0.0.1:1']);
    const discovery = '--spring.cloud.discovery.client.simple.instances.';
    launch('api-gateway', gateway, [
      '--spring.config.location=classpath:gateway-routes.yml', '--ticketflow.security.audience=ticketflow-api',
      '--ticketflow.security.cors-origins=http://localhost:4200',
      discovery + 'event-service[0].uri=' + url(event), discovery + 'ai-assistant-service[0].uri=' + url(assistant),
    ]);
    await ready(url(gateway) + '/api/events/12');
    await ready(url(assistant) + '/actuator/health');
  }
  browser = await chromium.launch({ channel: 'msedge', headless: !interactive,
    args: isolated ? ['--host-resolver-rules=MAP localhost:4200 127.0.0.1:' + front] : [] });
  const context = await browser.newContext({ viewport: interactive ? null : { width: 1360, height: 940 } });
  const page = await context.newPage();
  page.setDefaultTimeout(60000);
  // Ne jamais envoyer de requête métier à la pile de groupe depuis la fenêtre de test.
  if (isolated) await context.route('http://localhost:8080/**', async route => {
    const req = route.request();
    const target = new URL(req.url());
    if (!/^\/api\/(assistant\/|events(?:\/|$))/.test(target.pathname)) return route.fulfill({ status: 404 });
    if (target.pathname.startsWith('/api/events') && req.method() !== 'GET') return route.fulfill({ status: 405 });
    try {
      const response = await route.fetch({ url: url(gateway) + target.pathname + target.search, timeout: 55000, maxRedirects: 0 });
      await route.fulfill({ response });
    } catch { await route.abort().catch(() => {}); }
  });
  await page.goto('http://localhost:4200/');
  await page.getByRole('button', { name: /identifier/ }).click();
  await page.waitForURL(issuer + '/protocol/openid-connect/auth**');
  // Compte de démonstration du TP8 : identifiant et mot de passe identiques.
  const demoUser = 'youssef';
  for (const field of ['#username','#password']) await page.locator(field).fill(demoUser);
  await page.locator('#kc-login').click();
  await page.getByRole('link',{ name:'Assistant IA' }).click();
  await page.waitForURL(chatUrl);
  await page.locator('#assistant-message').waitFor();

  async function submit(button, text, status) {
    if (text) await page.locator('#assistant-message').fill(text);
    const response = page.waitForResponse(r => r.url().includes('/api/assistant/') && r.request().method() !== 'OPTIONS');
    await page.getByRole('button', { name:button, exact:true }).click();
    const result = await response;
    console.log(button, result.status());
    assert.equal(result.status(), status);
    if (text) return result.json();
  }
  if (interactive) {
    await page.bringToFront();
    await page.locator('#assistant-message').focus();
    console.log('Discussion libre : ' + chatUrl + ' (dans cette fenêtre Edge uniquement).');
    console.log('Q ou fermeture de cet onglet pour arrêter la démo.');
    if (process.stdin.isTTY) {
      process.stdin.setRawMode(true);
      process.stdin.on('data', data => {
        if (['q','Q','\u0003'].includes(String(data))) page.close().catch(() => {});
      });
    }
    const signal = process.env.TF_WEB_STOP_SIGNAL;
    if (signal) {
      while (!page.isClosed() && !existsSync(signal)) await sleep(400);
    } else {
      await page.waitForEvent('close',{ timeout:0 });
    }
  } else {
    const snap = async name => {
      if (!captures) return;
      mkdirSync(captures, { recursive:true });
      await page.locator('.conversation').evaluate(log => log.scrollTop = log.scrollHeight);
      await page.locator('section.assistant').screenshot({ path:resolve(captures,name+'.png') });
    };
    const filters = new URLSearchParams({ categorie:'CONCERT', page:'0', size:'10' });
    if (!isolated) {
      const [from,to] = execFileSync('java',[resolve(root,'tools/EventMonth.java'),
        process.env.ASSISTANT_ZONE || 'Africa/Casablanca'],{ encoding:'utf8', windowsHide:true }).trim().split(/\r?\n/);
      filters.set('from',from);
      filters.set('to',to);
    }
    const response = await fetch(url(gateway) + '/api/events?' + filters);
    assert.ok(response.ok, 'API Event indisponible');
    const events = await response.json();
    const question = isolated ? 'Quels concerts ?' : 'Quels concerts ce mois-ci ?';
    const chat = await submit('Envoyer', question, 200);
    if (!events.length) {
      assert.match(chat.answer,/Aucun événement/);
      console.log('Aucun concert dans la période vérifiée : relance et classement non validés.');
    } else {
      const reference = events[0];
      assert.deepEqual([...chat.answer.matchAll(/#(\d+)/g)].map(m=>Number(m[1])), events.slice(0,5).map(e=>e.id));
      const stock = await submit('Envoyer','Reste-t-il des places pour le premier ?',200);
      assert.ok(stock.answer.includes(reference.title) && stock.answer.includes('Places restantes : '+reference.remainingSeats+'.'));
      await page.locator('.message:not(.user)').filter({ hasText:'Places restantes :' }).waitFor();
      await snap('01-concerts-stock');
      const ranking = await submit('Recommander',question,200);
      assert.deepEqual(ranking.picks.map(p=>[p.eventId,p.title]), events.slice(0,3).map(e=>[e.id,e.title]));
      await page.locator('.recommendation a').first().waitFor();
      await snap('02-recommandations');
      const last = await submit('Envoyer','Et le dernier ?',200);
      assert.ok(last.answer.includes('(#'+ranking.picks.at(-1).eventId+')'));
      await page.locator('.message:not(.user)').filter({ hasText:last.answer }).waitFor();
      await snap('03-derniere-reference');
    }
    await submit('Nouvelle conversation','',204);
    await page.locator('.welcome').waitFor();
    console.log('OK : interface authentifiée, comparaison Event',isolated?'H2':'plateforme','et remise à zéro.');
  }
} catch (error) {
  console.error('Échec du test web :', error.name, error.stack?.match(/Test-ZainabWeb.mjs:\d+/)?.[0] || '', '— vérifier Keycloak, Gateway et Ollama.');
  process.exitCode = 1;
} finally {
  if (process.stdin.isTTY && process.stdin.isRaw) { process.stdin.setRawMode(false); process.stdin.pause(); }
  stop();
  await browser?.close();
}
