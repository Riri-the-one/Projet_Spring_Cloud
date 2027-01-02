// Avant une présentation : ferme les événements créés par les tests et publie trois événements propres.
// Usage : node tools/preparer-demo.mjs   (pile « ticketflow-reprise » démarrée ; peut être relancé sans doublon)
const API = 'http://localhost:8080/api/events';
const TESTS = /^(Concert|Concert navigateur|Expiration|Une place|Concurrence) [a-z0-9]{8}$/;
// Lieu = ville seule, et catégorie renseignée : le catalogue et l'assistant comparent ces deux champs à l'identique.
const DEMO = [
  { title: 'Nuit du jazz à Casablanca', venue: 'Casablanca', categorie: 'CONCERT', price: 180, capacity: 120, days: 21, description: 'Théâtre Mohammed V. Quartet et invités surprise.' },
  { title: 'Conférence Microservices', venue: 'Rabat', categorie: 'CONFERENCE', price: 0, capacity: 80, days: 35, description: 'Technopark. Spring Cloud, Kafka et retours d’expérience.' },
  { title: 'Finale étudiante de robotique', venue: 'Marrakech', categorie: 'AUTRE', price: 60, capacity: 200, days: 50, description: 'Palais des congrès. Démonstrations et remise des prix.' },
];
async function token(username) {
  const response = await fetch('http://localhost:8180/realms/ticketflow/protocol/openid-connect/token', {
    method: 'POST', body: new URLSearchParams({ client_id: 'ticketflow-cli', grant_type: 'password', username, password: username }),
  });
  if (!response.ok) throw new Error(`Connexion ${username} impossible (${response.status})`);
  return (await response.json()).access_token;
}
async function call(method, url, bearer, body) {
  const response = await fetch(url, { method, headers: { Authorization: `Bearer ${bearer}`, 'Content-Type': 'application/json' }, body: body && JSON.stringify(body) });
  if (!response.ok) throw new Error(`${method} ${url} : ${response.status}`);
  return response.json();
}
const [karim, amina] = await Promise.all([token('karim'), token('amina')]);
const events = await call('GET', `${API}/mine`, amina);
const leftovers = events.filter((event) => event.status === 'PUBLISHED' && TESTS.test(event.title));
for (const event of leftovers) await call('POST', `${API}/${event.id}/close`, amina);
// Versions précédentes des événements de démonstration (lieu « salle, ville », sans catégorie) : remplacées.
const isDemo = (event, demo) => event.title === demo.title && event.status === 'PUBLISHED';
const upToDate = (event, demo) => event.venue === demo.venue && event.categorie === demo.categorie;
const mine = await call('GET', `${API}/mine`, karim);
const outdated = mine.filter((event) => DEMO.some((demo) => isDemo(event, demo) && !upToDate(event, demo)));
for (const event of outdated) await call('POST', `${API}/${event.id}/close`, karim);
let created = 0;
for (const { days, ...event } of DEMO) {
  if (mine.some((item) => isDemo(item, event) && upToDate(item, event))) continue;
  const startsAt = new Date(Date.now() + days * 86400000);
  startsAt.setHours(20, 0, 0, 0);
  const { id } = await call('POST', API, karim, { ...event, startsAt: startsAt.toISOString() });
  await call('POST', `${API}/${id}/publish`, karim);
  created++;
}
console.log(`Catalogue prêt : ${leftovers.length} événement(s) de test fermé(s), ${outdated.length} ancien(s) remplacé(s), ${created} créé(s).`);
