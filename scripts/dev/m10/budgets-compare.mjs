import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

const [masterFile, nextFile] = process.argv.slice(2);
if (!masterFile || !nextFile) {
  console.error('usage: node budgets-compare.mjs <budgets-master.json> <budgets-next.json (budget-figures.mjs over next\'s run)>');
  process.exit(2);
}
const master = JSON.parse(readFileSync(resolve(masterFile), 'utf8'));
const next = JSON.parse(readFileSync(resolve(nextFile), 'utf8'));

const flat = (figures, prefix = '') => Object.entries(figures ?? {}).flatMap(([key, value]) =>
  value !== null && typeof value === 'object' ? flat(value, `${prefix}${key}.`) : typeof value === 'number' ? [[`${prefix}${key}`, value]] : []);

console.log('| run | figure | master | next |');
console.log('|---|---|---|---|');
for (const run of ['fullSpeed', 'throttled3x']) {
  const ours = next[run]?.figures ?? {};
  for (const [name, figures] of Object.entries(ours)) {
    if (name === 'browser') continue;
    const theirs = Object.fromEntries(flat(master[run]?.figures?.[name]));
    for (const [key, value] of flat(figures)) console.log(`| ${run} | ${name}.${key} | ${theirs[key] ?? 'not measured'} | ${value} |`);
  }
  const waiting = Object.keys(master[run]?.figures ?? {}).filter(name => name !== 'browser' && !(name in ours));
  if (waiting.length) console.log(`| ${run} | notYet on next | ${waiting.join(', ')} | |`);
  console.log(`| ${run} | outcome | ${master[run]?.passed.length ?? 0} passed, ${master[run]?.failed.length ?? 0} failed | ${next[run]?.passed.length ?? 0} passed, ${next[run]?.failed.length ?? 0} failed |`);
}
