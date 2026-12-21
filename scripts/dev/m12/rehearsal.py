import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request


ROOT = Path(__file__).resolve().parents[3]
HISTORY = ('109', '110', '111', '112', '113', '115', '116')
VERIFICATION = ('data-check', 'contracts', 'oracles', 'laws', 'reads', 'writes',
                'cross-read', 'budgets')
ROLLBACK = ('data-check', 'rollback-writes', 'old-reads', 'old-data-check',
            'old-exchanges', 'recovery-log')
UNDO = """BEGIN;
DROP INDEX public.finding_places_place_finding;
DROP INDEX public.findings_id_citekey;
DELETE FROM public.flyway_schema_history WHERE version = '117';
COMMIT;"""


def database_name(value):
    if not re.fullmatch(r'[a-z][a-z0-9_]{0,57}_test', value):
        raise ValueError('database must be a simple PostgreSQL name ending in _test')
    return value


def confined(path, parent):
    absolute = Path(os.path.abspath(path))
    if absolute == parent or parent not in absolute.parents:
        raise ValueError('paths must be strictly inside ' + str(parent))
    for part in (absolute, *absolute.parents):
        if part.is_symlink():
            raise ValueError('symlink refused: ' + str(part))
    return absolute


def staged(value, inputs):
    if Path(value).is_absolute():
        raise ValueError('staged paths must be relative to inputs')
    result = confined(inputs / value, inputs)
    if not result.is_file():
        raise ValueError('missing staged file: ' + str(result))
    return result


def options(argv):
    parser = argparse.ArgumentParser(description='M12 isolated test-cluster rehearsal')
    parser.add_argument('mode', choices=('rehearse', 'rollback'))
    parser.add_argument('--inputs', required=True, type=Path)
    parser.add_argument('--scratch', required=True, type=Path)
    parser.add_argument('--database', required=True)
    parser.add_argument('--fallback-database')
    parser.add_argument('--backup', required=True)
    parser.add_argument('--next-server', required=True)
    parser.add_argument('--old-server')
    parser.add_argument('--checks', required=True)
    parser.add_argument('--pg-bin', required=True, type=Path)
    parser.add_argument('--timeout', type=int, default=180)
    args = parser.parse_args(argv)
    args.database = database_name(args.database)
    args.inputs = confined(args.inputs, ROOT / 'target')
    args.scratch = confined(args.scratch, ROOT / 'target')
    if not args.inputs.is_dir() or args.scratch.exists():
        raise ValueError('inputs must exist and scratch must be a new directory')
    if args.inputs in args.scratch.parents or args.scratch in args.inputs.parents:
        raise ValueError('inputs and scratch must be separate trees')
    if any(path.is_symlink() for path in args.inputs.rglob('*')):
        raise ValueError('staged inputs must contain no symlinks')
    args.backup = staged(args.backup, args.inputs)
    args.next_server = staged(args.next_server, args.inputs)
    if args.mode == 'rollback':
        if not args.old_server or not args.fallback_database:
            raise ValueError('rollback needs --old-server and --fallback-database')
        args.old_server = staged(args.old_server, args.inputs)
        args.fallback_database = database_name(args.fallback_database)
        if args.fallback_database == args.database:
            raise ValueError('fallback must have a fresh database name')
    elif args.old_server or args.fallback_database:
        raise ValueError('old-server and fallback-database are rollback options')
    manifest = json.loads(staged(args.checks, args.inputs).read_text())
    required = VERIFICATION if args.mode == 'rehearse' else ROLLBACK
    if not isinstance(manifest, dict) or set(manifest) != set(required):
        raise ValueError('checks must name exactly: ' + ', '.join(required))
    args.checks = {key: staged(value, args.inputs) for key, value in manifest.items()}
    executables = [args.next_server, *args.checks.values()]
    if args.old_server:
        executables.append(args.old_server)
    if any(not os.access(path, os.X_OK) for path in executables):
        raise ValueError('servers and checks must be executable staged files')
    args.pg_bin = args.pg_bin.resolve(strict=True)
    for tool in ('psql', 'pg_restore'):
        if not os.access(args.pg_bin / tool, os.X_OK):
            raise ValueError('missing PostgreSQL executable: ' + tool)
    if args.timeout <= 0:
        raise ValueError('timeout must be positive')
    return args


class Rehearsal:
    def __init__(self, args):
        self.args = args
        self.owned = []
        self.environment = {}
        self.process = None
        self.server_log = None
        self.steps = []

    def record(self, name):
        self.steps.append(name)
        (self.args.scratch / 'steps.json').write_text(json.dumps(self.steps, indent=2) + '\n')

    def sql(self, database, statement):
        result = subprocess.run(
            [str(self.args.pg_bin / 'psql'), '-X', '-w', '-h', '127.0.0.1',
             '-p', '55473', '-U', 'histmersion', '-d', database, '-At',
             '-v', 'ON_ERROR_STOP=1', '-c', statement],
            env=self.environment, check=True, text=True, capture_output=True,
            timeout=self.args.timeout)
        return result.stdout.strip()

    def isolated(self, database, side):
        home = self.args.scratch / side
        home.mkdir(exist_ok=True)
        with socket.socket() as listener:
            listener.bind(('127.0.0.1', 0))
            port = listener.getsockname()[1]
        env = {'PATH': str(self.args.pg_bin) + os.pathsep + '/usr/bin:/bin',
               'HOME': str(home), 'TMPDIR': str(home), 'LANG': 'C',
               'JAVA_TOOL_OPTIONS': '-Duser.home=' + str(home) + ' -Djava.io.tmpdir=' + str(home),
               'PGPASSFILE': str(home / 'no-password-file'),
               'PGCONNECT_TIMEOUT': '5', 'HISTMERSION_DB_USER': 'histmersion',
               'HISTMERSION_DB_PASS': '', 'HISTMERSION_BIND': '127.0.0.1',
               'HISTMERSION_PORT': str(port), 'HISTMERSION_PG_PORT': '55473',
               'HISTMERSION_DB_URL': 'jdbc:postgresql://127.0.0.1:55473/' + database,
               'HISTMERSION_RUNTIME': 'false', 'HISTMERSION_SERVICE': 'none',
               'HISTMERSION_INIT_AUTO': 'false', 'HISTMERSION_AGENTS_ENABLED': 'false',
               'HISTMERSION_AGENTS_GENERATE': 'false', 'HF_HUB_OFFLINE': '1',
               'HISTMERSION_BASEMAP_TERRAIN_ON_DEMAND': 'false',
               'HISTMERSION_BASEMAP_VECTOR_ON_DEMAND': 'false',
               'HISTMERSION_BASEMAP_BATHYMETRY_ON_DEMAND': 'false',
               'HISTMERSION_CONVERTER_URL': 'http://127.0.0.1:1',
               'HISTMERSION_PUBLIC_URL': 'http://127.0.0.1:' + str(port),
               'HISTMERSION_SERVER_URL': 'http://127.0.0.1:' + str(port),
               'M12_DATABASE': database, 'M12_SCRATCH': str(self.args.scratch),
               'M12_INPUTS': str(self.args.inputs)}
        folders = {'XDG_CONFIG_HOME': 'config', 'XDG_CACHE_HOME': 'cache',
                   'XDG_DATA_HOME': 'xdg-data', 'XDG_STATE_HOME': 'state',
                   'HISTMERSION_DATA_DIR': 'data', 'HISTMERSION_SPOOL_DIR': 'spool',
                   'HISTMERSION_ACQUIRE_SPOOL_DIR': 'acquire-spool',
                   'HISTMERSION_CORPUS_DIR': 'corpus', 'HISTMERSION_BACKUPS_DIR': 'backups',
                   'HISTMERSION_LOG_DIR': 'logs', 'HISTMERSION_INIT_DATA_DIR': 'init',
                   'HISTMERSION_BUNDLES_DIR': 'bundles', 'HISTMERSION_BASEMAP_DIR': 'basemap',
                   'HISTMERSION_GAZETTEER_DIR': 'gazetteer',
                   'HISTMERSION_GAZETTEER_LPF_DIR': 'lpf', 'HISTMERSION_PLACES_DIR': 'places',
                   'HISTMERSION_CALIBRE_LIBRARY_DIR': 'calibre',
                   'HISTMERSION_CALIBRE_ORIGINALS_DIR': 'calibre-originals',
                   'HISTMERSION_AGENTS_PROMPTS_DIR': 'prompts',
                   'HISTMERSION_AGENTS_CLAUDE_CONFIG_DIR': 'claude',
                   'HISTMERSION_AGENTS_RUNTIMES_DIR': 'agents', 'CODEX_HOME': 'codex'}
        collection = self.args.scratch / ('fallback-collection' if side == 'fallback' else 'collection')
        collection.mkdir(exist_ok=True)
        for key, folder in folders.items():
            base = collection if key.startswith('HISTMERSION_') else home
            path = base / folder
            path.mkdir(exist_ok=True)
            env[key] = str(path)
        config = home / 'histmersion.conf'
        config.touch()
        env['HISTMERSION_CONFIG'] = str(config)
        return env

    def space(self):
        if shutil.disk_usage(self.args.scratch).free < 10 * 1024 ** 3:
            raise ValueError('rehearsal requires at least 10 GiB free')

    def restore(self, database):
        self.space()
        self.sql('postgres', 'CREATE DATABASE ' + database + ' TEMPLATE template0')
        self.owned.append(database)
        with (self.args.scratch / (database + '-restore.log')).open('wb') as log:
            subprocess.run([str(self.args.pg_bin / 'pg_restore'), '-w', '-h', '127.0.0.1',
                            '-p', '55473', '-U', 'histmersion', '-d', database,
                            '--no-owner', '--no-privileges', '--exit-on-error',
                            str(self.args.backup)], env=self.environment, check=True,
                           stdout=log, stderr=subprocess.STDOUT, timeout=self.args.timeout)
        self.history(database, HISTORY)
        self.space()
        self.record('restore:' + database)

    def history(self, database, expected):
        actual = self.sql(database, 'SELECT version FROM public.flyway_schema_history '
                          'WHERE success ORDER BY installed_rank').splitlines()
        failed = self.sql(database, 'SELECT count(*) FROM public.flyway_schema_history WHERE NOT success')
        if actual != list(expected) or failed != '0':
            raise ValueError('unexpected Flyway history: ' + repr(actual) + '; failed=' + failed)

    def command(self, executable, name, *arguments):
        with (self.args.scratch / (name + '.log')).open('wb') as log:
            subprocess.run([str(executable), *arguments], cwd=self.args.scratch,
                           env=self.environment, stdout=log, stderr=subprocess.STDOUT,
                           check=True, timeout=self.args.timeout)
        self.record(name)

    def check(self, name, stage=None):
        self.command(self.args.checks[name], stage or name)

    def start(self, executable, name):
        self.space()
        self.server_log = (self.args.scratch / (name + '.log')).open('wb')
        self.process = subprocess.Popen([str(executable)], cwd=self.args.scratch,
                                        env=self.environment, stdout=self.server_log,
                                        stderr=subprocess.STDOUT, start_new_session=True)
        deadline = time.monotonic() + self.args.timeout
        health = self.environment['HISTMERSION_SERVER_URL'] + '/api/health'
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        while time.monotonic() < deadline:
            if self.process.poll() is not None:
                raise ValueError(name + ' exited before readiness; see its log')
            try:
                with opener.open(health, timeout=1) as response:
                    if response.status == 200:
                        self.record(name)
                        return
            except (OSError, urllib.error.URLError):
                pass
            threading.Event().wait(0.1)
        raise ValueError(name + ' readiness timed out')

    def stop(self):
        if self.process is not None:
            if self.process.poll() is None:
                try:
                    os.killpg(self.process.pid, signal.SIGTERM)
                except ProcessLookupError:
                    pass
                try:
                    self.process.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    os.killpg(self.process.pid, signal.SIGKILL)
                    self.process.wait(timeout=5)
            self.process = None
        if self.server_log is not None:
            self.server_log.close()
            self.server_log = None

    def run(self):
        self.args.scratch.mkdir(parents=True)
        self.environment = self.isolated(self.args.database, 'next')
        with self.args.backup.open('rb') as backup:
            digest = hashlib.file_digest(backup, 'sha256').hexdigest()
        (self.args.scratch / 'backup.sha256').write_text(digest + '\n')
        try:
            for name in filter(None, (self.args.database, self.args.fallback_database)):
                if self.sql('postgres', "SELECT 1 FROM pg_database WHERE datname = '" + name + "'"):
                    raise ValueError('database already exists: ' + name)
            self.restore(self.args.database)
            self.check('data-check')
            self.command(self.args.next_server, 'correct-spans', '--correct-spans')
            self.history(self.args.database, HISTORY)
            self.check('data-check', 'data-check-after-correction')
            self.start(self.args.next_server, 'next-start')
            self.history(self.args.database, (*HISTORY, '117'))
            indexes = self.sql(self.args.database, "SELECT count(*) FROM pg_indexes WHERE schemaname = 'public' "
                               "AND indexname IN ('finding_places_place_finding', 'findings_id_citekey')")
            if indexes != '2':
                raise ValueError('V117 indexes are missing')
            if self.args.mode == 'rehearse':
                for check in VERIFICATION[1:]:
                    self.check(check)
            else:
                self.check('rollback-writes')
                self.stop()
                self.history(self.args.database, (*HISTORY, '117'))
                self.sql(self.args.database, UNDO)
                self.history(self.args.database, HISTORY)
                self.record('undo-v117')
                self.environment = self.isolated(self.args.database, 'old')
                self.start(self.args.old_server, 'old-start')
                self.history(self.args.database, HISTORY)
                for check in ('old-reads', 'old-data-check', 'old-exchanges'):
                    self.check(check)
                self.stop()
                self.restore(self.args.fallback_database)
                self.environment = self.isolated(self.args.fallback_database, 'fallback')
                self.start(self.args.old_server, 'fallback-start')
                self.check('recovery-log')
        finally:
            self.stop()
            for database in reversed(self.owned):
                self.sql('postgres', 'DROP DATABASE ' + database)
        self.record('passed')


def main(argv=None):
    def interrupted(signum, frame):
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, interrupted)
    try:
        Rehearsal(options(sys.argv[1:] if argv is None else argv)).run()
    except KeyboardInterrupt:
        print('rehearsal interrupted', file=sys.stderr)
        return 130
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
