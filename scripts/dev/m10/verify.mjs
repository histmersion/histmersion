import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { gunzipSync } from 'node:zlib';

const here = dirname(new URL(import.meta.url).pathname);
const [answersArg, itemsArg] = process.argv.slice(2);
if (!answersArg || !itemsArg) {
  console.error('usage: node verify.mjs <answers directory> <items file>');
  process.exit(2);
}
const answersDir = resolve(answersArg);
const items = JSON.parse(readFileSync(resolve(itemsArg), 'utf8')).items;
const scenarios = JSON.parse(readFileSync(join(here, 'scenarios.json'), 'utf8')).scenarios
  .filter(s => [...JSON.stringify(s.steps).matchAll(/\{([A-Z]+)\}/g)].every(([, key]) => key in items));
const entries = readFileSync(join(answersDir, 'index.txt'), 'utf8').trim().split('\n').map(line => line.split(' '));

const problems = [];
const indexed = new Map(entries.map(([file, sha, slice]) => [file, { sha, slice }]));
for (const scenario of scenarios) {
  const file = [`${scenario.area}/${scenario.name}.txt`, `${scenario.area}/${scenario.name}.txt.gz`].find(name => indexed.has(name))
    ?? `${scenario.area}/${scenario.name}.txt`;
  const entry = indexed.get(file);
  if (!entry) { problems.push(`${file}: not in the index`); continue; }
  if (entry.slice !== scenario.slice) problems.push(`${file}: slice ${entry.slice} in the index, ${scenario.slice} in the scenarios`);
  if (!existsSync(join(answersDir, file))) { problems.push(`${file}: indexed, but the answer is not here`); continue; }
  const stored = readFileSync(join(answersDir, file));
  const text = (file.endsWith('.gz') ? gunzipSync(stored) : stored).toString('utf8');
  const sha = createHash('sha256').update(text).digest('hex');
  if (sha !== entry.sha) problems.push(`${file}: SHA-256 ${sha}, frozen as ${entry.sha}`);
  if (!text.startsWith(`scenario ${scenario.area}/${scenario.name}\n`)) problems.push(`${file}: names another scenario`);
  for (const viewport of ['phone 390x844', 'tablet 820x1180', 'desktop 1440x900'])
    if (!text.includes(`\n== ${viewport}\n`)) problems.push(`${file}: no ${viewport} capture`);
}
if (entries.length !== scenarios.length) problems.push(`${entries.length} answers indexed, ${scenarios.length} scenarios`);
if (problems.length) {
  console.error(problems.join('\n'));
  process.exit(1);
}
console.log(`${scenarios.length} frozen answers match their SHA-256 and scenarios`);
