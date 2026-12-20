import { existsSync, readFileSync } from 'node:fs';
import { homedir, platform } from 'node:os';
import { delimiter, join, resolve } from 'node:path';

const [logFile, repositoryArg] = process.argv.slice(2);
if (!logFile) {
  console.error('usage: node classpath.mjs <log of sbt "show server/Runtime/fullClasspath"> [repository]');
  process.exit(2);
}
const repository = resolve(repositoryArg ?? '.');
const coursierCache = process.env.COURSIER_CACHE ??
  (platform() === 'darwin' ? join(homedir(), 'Library/Caches/Coursier/v1') : join(process.env.XDG_CACHE_HOME ?? join(homedir(), '.cache'), 'coursier/v1'));
const roots = { OUT: join(repository, 'target/out'), CSR_CACHE: coursierCache, BASE: repository };

const entries = readFileSync(resolve(logFile), 'utf8').split('\n')
  .map(line => line.match(/^(?:\[info\] )?\* Attributed\(([^)>]+)/)?.[1])
  .filter(Boolean)
  .map(entry => entry.replace(/^\$\{([A-Z_]+)\}/, (whole, root) => {
    if (!(root in roots)) throw new Error(`an unknown class path root ${whole}`);
    return roots[root];
  }));
if (entries.length === 0) throw new Error(`no class path entries in ${logFile}`);
const missing = entries.filter(entry => !existsSync(entry));
if (missing.length) throw new Error(`class path entries that do not exist:\n${missing.join('\n')}`);
process.stdout.write(`${entries.join(delimiter)}\n`);
