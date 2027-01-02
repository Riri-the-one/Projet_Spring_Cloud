// Démo locale : le même client public et le même compte fictif que test-reprise.mjs.
import { createInterface } from 'node:readline/promises';
import { stdin, stdout } from 'node:process';

const realm = 'http://localhost:8180/realms/ticketflow';
const gateway = 'http://localhost:8080/api/assistant';
const consoleIO = createInterface({ input: stdin, output: stdout });
async function ask(line) {
  const login = await fetch(realm + '/protocol/openid-connect/token', {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(8000),
    body: new URLSearchParams({ client_id: 'ticketflow-cli', grant_type: 'password', username: 'salma', password: 'salma' }),
  });
  if (!login.ok) throw new Error('Keycloak HTTP ' + login.status);
  const token = (await login.json()).access_token;
  const reset = line === '/reset';
  const recommend = line.startsWith('/reco ');
  const path = reset ? '/conversation' : recommend ? '/recommendations' : '/chat';
  const response = await fetch(gateway + path, {
    method: reset ? 'DELETE' : 'POST', redirect: 'error', signal: AbortSignal.timeout(55000),
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    body: reset ? undefined : JSON.stringify(recommend ? { wish: line.slice(6) } : { message: line }),
  });
  if (!response.ok) {
    console.error('Assistant HTTP ' + response.status);
    return;
  }
  if (reset) return console.log('Contexte effacé (' + response.status + ').');
  const reply = await response.json();
  console.log(recommend ? reply.picks : reply.answer);
}
try {
  console.log('TicketFlow local · salma · /reco souhait · /reset · exit');
  for (;;) {
    const line = (await consoleIO.question('> ')).trim();
    if (line === 'exit') break;
    if (line) await ask(line);
  }
} catch (error) {
  console.error('Démo interrompue : ' + error.name);
  process.exitCode = 1;
} finally {
  consoleIO.close();
}
