import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { join, resolve } from 'node:path';
import { gunzipSync } from 'node:zlib';

export const repository = resolve(fileURLToPath(new URL('../../../..', import.meta.url)));
export const fixtureAnswers = join(repository, 'modules/server/util/src/test/resources/oracle/web/fixture');
export const scenariosFile = join(repository, 'scripts/dev/m10/scenarios.json');
export const fixtureItemsFile = join(repository, 'scripts/dev/m10/items.fixture.json');
export const seedScript = join(repository, 'scripts/dev/m10/seed-fixture.mjs');
export const slicesFile = fileURLToPath(new URL('./slices.json', import.meta.url));

export const sha256 = text => createHash('sha256').update(text).digest('hex');

export function readIndex(answersDir) {
  return readFileSync(join(answersDir, 'index.txt'), 'utf8').trim().split('\n').map(line => {
    const [file, sha, slice] = line.split(' ');
    if (!file || !/^[0-9a-f]{64}$/.test(sha ?? '') || !/^S\d+$/.test(slice ?? '')) throw new Error(`a malformed index line: ${line}`);
    return { file, sha, slice, scenario: file.replace(/\.txt(\.gz)?$/, '') };
  });
}

export function readAnswer(answersDir, entry) {
  const path = join(answersDir, entry.file);
  if (!existsSync(path)) throw new Error(`${entry.file}: indexed, but not in ${answersDir}`);
  const stored = readFileSync(path);
  const text = (entry.file.endsWith('.gz') ? gunzipSync(stored) : stored).toString('utf8');
  const actual = sha256(text);
  if (actual !== entry.sha) throw new Error(`${entry.file}: SHA-256 ${actual}, frozen as ${entry.sha}`);
  return text;
}

export function readScenarios(file = scenariosFile) {
  return JSON.parse(readFileSync(file, 'utf8')).scenarios;
}

export function readSlices(file = slicesFile) {
  const slices = JSON.parse(readFileSync(file, 'utf8'));
  return { built: new Set(slices.built), pending: new Map(Object.entries(slices.pending ?? {})) };
}

export function verdictOf(entry, slices) {
  if (!slices.built.has(entry.slice)) return { state: 'notYet', reason: `${entry.slice} is not built on next` };
  const pending = slices.pending.get(entry.scenario);
  if (pending) return { state: 'notYet', reason: pending };
  return { state: 'replay' };
}

export function plan(index, scenarios, slices) {
  const byName = new Map(scenarios.map(scenario => [`${scenario.area}/${scenario.name}`, scenario]));
  return index.map(entry => {
    const scenario = byName.get(entry.scenario);
    if (!scenario) throw new Error(`${entry.file}: no scenario ${entry.scenario} in scenarios.json`);
    if (scenario.slice !== entry.slice) throw new Error(`${entry.file}: slice ${entry.slice} in the index, ${scenario.slice} in the scenarios`);
    return { entry, scenario, ...verdictOf(entry, slices) };
  });
}
