import { spawn, spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ownerKeyBeside } from './key.mjs';

export const basemapFixture = fileURLToPath(new URL('../fixtures/basemap', import.meta.url));

export function databaseOf(jdbcUrl) {
  const match = jdbcUrl.match(/^jdbc:postgresql:\/\/([^:/]+):(\d+)\/([^?]+)/);
  if (!match) throw new Error(`not a jdbc:postgresql URL: ${jdbcUrl}`);
  return { host: match[1], port: Number(match[2]), name: match[3] };
}

export function jdbcUrlOf(database) {
  return `jdbc:postgresql://${database.host}:${database.port}/${database.name}`;
}

export function refusedName(name) {
  return name.endsWith('_test') ? null : `refusing ${name}: the browser harness writes only to a *_test database`;
}

function postgres(command, database, ...args) {
  const done = spawnSync(command, ['-h', database.host, '-p', String(database.port), '-U', 'histmersion', ...args], { encoding: 'utf8' });
  if (done.error) throw new Error(`${command}: ${done.error.message} (PostgreSQL's bin directory on PATH?)`);
  if (done.status !== 0) throw new Error(`${command} ${args.join(' ')}: ${done.stderr.trim()}`);
}

export function freshDatabase(cluster, name) {
  const refused = refusedName(name);
  if (refused) throw new Error(refused);
  const database = { ...cluster, name };
  postgres('dropdb', database, '--if-exists', '--force', name);
  postgres('createdb', database, name);
  return database;
}

export function dropDatabase(database) {
  const refused = refusedName(database.name);
  if (refused) throw new Error(refused);
  postgres('dropdb', database, '--if-exists', '--force', database.name);
}

export function serverClasspath() {
  const named = process.env.HISTMERSION_SERVER_CLASSPATH;
  if (!named) return null;
  return existsSync(named) ? readFileSync(named, 'utf8').trim() : named;
}

const quoted = value => JSON.stringify(value);

export function scratchConfig(scratch) {
  const paths = {
    'backups.dir': join(scratch, 'backups'),
    'bundles.dir': join(scratch, 'bundles'),
    'runtime.data-dir': join(scratch, 'runtime'),
    'converter.spool-dir': join(scratch, 'converter'),
    'acquire.spool-dir': join(scratch, 'acquire'),
    'basemap.dir': join(scratch, 'basemap'),
  };
  return `histmersion {\n${Object.entries(paths).map(([key, value]) => `  ${key} = ${quoted(value)}`).join('\n')}\n  server.shutdown-grace-seconds = 0\n}\n`;
}

export async function startNext({ classpath, database, startupMs = 300000, log = () => {} }) {
  const scratch = mkdtempSync(join(tmpdir(), 'histmersion-browser-'));
  for (const directory of ['home', 'data', 'tmp', 'backups', 'bundles', 'runtime', 'converter', 'acquire', 'basemap'])
    mkdirSync(join(scratch, directory), { recursive: true });
  cpSync(basemapFixture, join(scratch, 'basemap'), { recursive: true, filter: source => !source.endsWith('README.md') });
  const config = join(scratch, 'histmersion.conf');
  writeFileSync(config, scratchConfig(scratch));
  const environment = Object.fromEntries(Object.entries(process.env).filter(([key]) => !key.startsWith('HISTMERSION_')));
  Object.assign(environment, {
    HOME: join(scratch, 'home'),
    XDG_CONFIG_HOME: join(scratch, 'home/.config'),
    XDG_CACHE_HOME: join(scratch, 'home/.cache'),
    XDG_DATA_HOME: join(scratch, 'home/.local/share'),
    HISTMERSION_CONFIG: config,
    HISTMERSION_DATA_DIR: join(scratch, 'data'),
    HISTMERSION_RUNTIME: 'false',
    HISTMERSION_AGENTS_ENABLED: 'false',
    HISTMERSION_DB_URL: jdbcUrlOf(database),
    HISTMERSION_DB_USER: 'histmersion',
    HISTMERSION_DB_PASS: '',
    HISTMERSION_PORT: '0',
  });
  const child = spawn('java', ['--sun-misc-unsafe-memory-access=allow', '-Xss4m', '-Xmx2g', `-Djava.io.tmpdir=${join(scratch, 'tmp')}`,
    '-cp', classpath, 'com.histmersion.server.histmersionServer'], { env: environment, stdio: ['ignore', 'pipe', 'pipe'] });
  const orphaned = () => child.kill('SIGKILL');
  process.once('exit', orphaned);
  const output = [];
  const port = await new Promise((resolvePort, reject) => {
    const timer = setTimeout(() => reject(new Error(`next's server did not listen within ${startupMs} ms:\n${output.slice(-40).join('\n')}`)), startupMs);
    const read = chunk => {
      for (const line of chunk.toString('utf8').split('\n')) {
        if (!line) continue;
        output.push(line);
        log(line);
        const listening = line.match(/Histmersion listening on .*, port (\d+)/);
        if (listening) { clearTimeout(timer); resolvePort(Number(listening[1])); }
      }
    };
    child.stdout.on('data', read);
    child.stderr.on('data', read);
    child.on('exit', code => { clearTimeout(timer); reject(new Error(`next's server exited with ${code} before listening:\n${output.slice(-40).join('\n')}`)); });
  });
  const stop = async () => {
    if (child.exitCode === null) {
      const exited = new Promise(resolveExit => child.on('exit', resolveExit));
      child.kill('SIGTERM');
      const killer = setTimeout(() => child.kill('SIGKILL'), 20000);
      await exited;
      clearTimeout(killer);
    }
    process.removeListener('exit', orphaned);
    rmSync(scratch, { recursive: true, force: true });
  };
  let key;
  try {
    key = ownerKeyBeside(config);
  } catch (error) {
    await stop();
    throw error;
  }
  return { url: `http://127.0.0.1:${port}`, scratch, output, stop, key };
}
