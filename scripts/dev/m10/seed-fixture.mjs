import { writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

const serverUrl = process.env.HISTMERSION_SERVER_URL;
const key = process.env.HISTMERSION_TOKEN;
const itemsFile = process.argv[2];
if (!serverUrl || !itemsFile) {
  console.error('usage: HISTMERSION_SERVER_URL=<a server on a fresh *_test database> [HISTMERSION_TOKEN=<its owner key>] node seed-fixture.mjs <items file to write>');
  process.exit(2);
}

async function call(method, path, body) {
  const response = await fetch(new URL(path, serverUrl), {
    method,
    headers: { 'content-type': 'application/json', ...(key ? { authorization: `Bearer ${key}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${text.slice(0, 400)}`);
  return text ? JSON.parse(text) : null;
}

const sources = [
  {
    citekey: 'zz_m10_harbour', title: 'Zz harbour works of a coastal town', authors: ['Zz Author One'], year: 2001,
    tags: ['harbour', 'bronze-age'], regions: ['Aegean'], periodStart: -1600, periodEnd: -1100,
    findings: [
      { claim: 'A breakwater of dressed stone was built.', region: 'Zz bay', lon: 23.73, lat: 37.94, periodStart: -1500, periodEnd: -1300, confidence: 'high', tags: ['harbour'] },
      { claim: 'The harbour silted up.', region: 'Zz bay', lon: 23.75, lat: 37.93, periodStart: -1200, periodEnd: -1100, confidence: 'medium' },
    ],
  },
  {
    citekey: 'zz_m10_palace', title: 'Zz a palace and its storerooms', authors: ['Zz Author Two', 'Zz Author Three'], year: 2010,
    tags: ['palace'], regions: ['Argolid'], periodStart: -1400, periodEnd: -1200,
    findings: [
      { claim: 'Storerooms held oil jars.', region: 'Zz hill', lon: 22.76, lat: 37.73, periodStart: -1400, periodEnd: -1250, confidence: 'high', tags: ['palace'] },
      { claim: 'The palace burned.', region: 'Zz hill', lon: 22.76, lat: 37.73, periodStart: -1200, periodEnd: -1190, confidence: 'contested' },
    ],
    edges: [{ dst: 'zz_m10_harbour', kind: 'cites' }],
  },
  {
    citekey: 'zz_m10_survey', title: 'Zz a survey of island sites', authors: ['Zz Author Four'], year: 2019,
    tags: ['survey'], regions: ['Cyclades'], periodStart: -3000, periodEnd: -1000,
    findings: [
      { claim: 'Twelve sites were recorded.', region: 'Zz island', lon: 25.4, lat: 36.4, periodStart: -3000, periodEnd: -2000, confidence: 'low' },
    ],
    edges: [{ dst: 'zz_m10_palace', kind: 'cites' }],
  },
];

for (const { citekey, ...source } of sources) await call('PUT', `/api/sources/${citekey}`, source);

await call('PUT', '/api/articles/zz_m10_article', {
  title: 'Zz harbours and palaces',
  kind: 'concept',
  body: 'Zz harbours were built in the late bronze age [[zz_m10_harbour]]. A palace stored oil [[zz_m10_palace]].\n',
  summary: 'Zz a synthetic article for the web capture.',
  tags: ['harbour'],
  periodStart: -1600,
  periodEnd: -1100,
});

const place = await call('POST', '/api/places', {
  label: 'Zz harbour town', kind: 'site', lon: 23.74, lat: 37.94, source: 'Zz synthetic fixture', periodStart: -1600, periodEnd: -1000,
});

await call('PUT', '/api/events/zz_m10_fire', {
  label: 'Zz the palace fire',
  kind: 'destruction',
  timeSpan: { notBefore: -1200, notAfter: -1190 },
  geometry: JSON.stringify({ type: 'Point', coordinates: [22.76, 37.73] }),
  citekey: 'zz_m10_palace',
});

await call('PUT', '/api/goals/zz-m10-goal', { title: 'Zz harbours of the bronze age', status: 'seeding' });
await call('POST', '/api/queue/tasks', { text: 'Zz check the breakwater dating' });
await call('POST', '/api/queue/acquire', { text: 'Zz a monograph on the harbour' });

const items = { CITEKEY: 'zz_m10_palace', ARTICLE: 'zz_m10_article', PLACE: place.id, EVENT: 'zz_m10_fire', GOAL: 'zz-m10-goal' };
writeFileSync(resolve(itemsFile), `${JSON.stringify({ database: 'a fresh database seeded by seed-fixture.mjs', items }, null, 2)}\n`);
console.log(JSON.stringify(items));
