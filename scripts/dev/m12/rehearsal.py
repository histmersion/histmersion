import argparse
import fnmatch
import hashlib
import importlib.util
import ipaddress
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
VERIFICATION = ('continuation', 'stores', 'budgets')
BEFORE_CORRECTION = {'CorrectableSpan'}
AWAITING_MIGRATION = {'Missing', 'Refused'}
CANDIDATE_PORT = 18800
LIVE_PORTS = {8000, 5433, 8100, 18000, 15433, 18100}
RESTORE_RESERVE = 40 * 1024 ** 3
RESERVE = 10 * 1024 ** 3
MEMORY_RESERVE = 25
STORES = ('uploads', 'gazetteer', 'bundles')
CREDENTIAL_NAMES = ('auth.json', '.credentials.json', 'credentials', 'credentials.*', 'secrets', 'secrets.*',
                    '*.secret', 'token', 'token.*', '*.token', '.env', '.env.*', '*.key', '*.pem', '*.p12',
                    'id_rsa*', 'id_ed25519*', '.netrc', '.codex', '.claude', '.claude.json', 'codex', 'claude')
TAILNET = (ipaddress.ip_network('100.64.0.0/10'), ipaddress.ip_network('fd7a:115c:a1e0::/48'))
REMOTE_NAMES = ('cp-m4.mjk-empire', 'macbook-chili-piper.taila0b104.ts.net')
PASSED_PREFIXES = ('HISTMERSION_PLUGIN_SECRET_',)
PASSED_NAMES = frozenset({'HISTMERSION_JVM_OPTS'})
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


def migration_versions(text):
    versions = []
    for line in text.splitlines():
        found = re.fullmatch(r'V(\d+)__[A-Za-z0-9_]+\.sql', line.strip())
        if line.strip() and not found:
            raise ValueError('migrations must list V###__name.sql files, one per line: ' + line)
        if found:
            versions.append(str(int(found.group(1))))
    if tuple(versions[:len(HISTORY)]) != HISTORY or len(set(versions)) != len(versions):
        raise ValueError('the candidate migrations must begin with the adopted history ' + ' '.join(HISTORY))
    if [int(version) for version in versions] != sorted(int(version) for version in versions):
        raise ValueError('the candidate migrations must be in version order')
    return tuple(versions)


def reader_role(database):
    return 'm12_reader_' + hashlib.sha256(database.encode()).hexdigest()[:12]


def written_tables(sql_text):
    names = re.findall(r'\b(?:CREATE\s+TABLE(?:\s+IF\s+NOT\s+EXISTS)?|ALTER\s+TABLE(?:\s+IF\s+EXISTS)?(?:\s+ONLY)?|'
                       r'UPDATE(?:\s+ONLY)?|INSERT\s+INTO|DELETE\s+FROM)\s+(?:public\.)?"?([a-z_][a-z0-9_]*)"?',
                       sql_text, flags=re.IGNORECASE)
    return frozenset(name.lower() for name in names)


def pending_tables(root=ROOT):
    tables = set()
    for path in sorted(root.glob('modules/**/src/main/resources/db/migration/V*__*.sql')):
        found = re.fullmatch(r'V(\d+)__[A-Za-z0-9_]+\.sql', path.name)
        if found and int(found.group(1)) > int(HISTORY[-1]):
            tables |= written_tables(path.read_text())
    return frozenset(tables)


def judged(report_path, status, stage, pending=frozenset()):
    report = json.loads(report_path.read_text())
    problems = report.get('problems', [])
    awaiting = {problem['kind'] for problem in problems
                if problem['kind'] in AWAITING_MIGRATION and problem.get('table') in pending}
    kinds = {problem['kind'] for problem in problems
             if not (problem['kind'] in AWAITING_MIGRATION and problem.get('table') in pending)}
    if stage == 'before':
        if status not in (0, 2) or not kinds <= BEFORE_CORRECTION:
            raise ValueError('data check before the correction found more than correctable spans: ' +
                             ', '.join(sorted(kinds - BEFORE_CORRECTION)) + '; exit ' + str(status))
    elif stage == 'after':
        if status not in (0, 2) or kinds or (status == 2 and not awaiting) or (status == 0 and problems):
            raise ValueError('data check after the correction is not clean: ' + ', '.join(sorted(kinds)) +
                             '; exit ' + str(status))
    elif status != 0 or problems:
        raise ValueError('data check after the first start is not clean: ' +
                         ', '.join(sorted({problem['kind'] for problem in problems})) + '; exit ' + str(status))
    return report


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
    parser.add_argument('--migrations')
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
    if args.mode == 'rehearse':
        if not args.migrations:
            raise ValueError('rehearse needs --migrations: the candidate\'s db/migration/index.txt, staged')
        args.migrations = migration_versions(staged(args.migrations, args.inputs).read_text())
    elif args.migrations:
        raise ValueError('migrations is a rehearse option')
    else:
        args.migrations = (*HISTORY, '117')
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
        self.roles = []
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

    def space(self, reserve=RESERVE):
        if shutil.disk_usage(self.args.scratch).free < reserve:
            raise ValueError('rehearsal requires at least ' + str(reserve // 1024 ** 3) + ' GiB free')

    def reader(self, database):
        role = reader_role(database)
        if (database, role) not in self.roles:
            exists = self.sql(database, "SELECT 1 FROM pg_roles WHERE rolname = '" + role + "'")
            if exists:
                raise ValueError('the read-only role already exists: ' + role)
            self.sql(database, 'CREATE ROLE ' + role + " LOGIN PASSWORD 'm12-data-check'")
            self.roles.append((database, role))
            self.sql(database, 'GRANT USAGE ON SCHEMA public TO ' + role)
        self.sql(database, 'GRANT SELECT ON ALL TABLES IN SCHEMA public TO ' + role)
        return role

    def data_check(self, server, database, stage, name):
        role = self.reader(database)
        report = self.args.scratch / (name + '.json')
        url = ('jdbc:postgresql://127.0.0.1:55473/' + database + '?user=' + role + '&password=m12-data-check')
        with (self.args.scratch / (name + '.log')).open('wb') as log:
            status = subprocess.run([str(server), '--data-check', url, str(report)], cwd=self.args.scratch,
                                    env=self.environment, stdout=log, stderr=subprocess.STDOUT,
                                    timeout=self.args.timeout).returncode
        if not report.is_file():
            raise ValueError(name + ' wrote no report; exit ' + str(status) + ', see its log')
        judged(report, status, stage, pending_tables())
        self.record(name)

    def drop_roles(self):
        for database, role in reversed(self.roles):
            self.sql(database, 'DROP OWNED BY ' + role)
            self.sql(database, 'DROP ROLE ' + role)
        self.roles = []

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
            if self.args.mode == 'rehearse':
                self.data_check(self.args.next_server, self.args.database, 'before', 'data-check')
            else:
                self.check('data-check')
            self.command(self.args.next_server, 'correct-spans', '--correct-spans')
            self.history(self.args.database, HISTORY)
            if self.args.mode == 'rehearse':
                self.data_check(self.args.next_server, self.args.database, 'after', 'data-check-after-correction')
            else:
                self.check('data-check', 'data-check-after-correction')
            self.start(self.args.next_server, 'next-start')
            self.history(self.args.database, self.args.migrations)
            indexes = self.sql(self.args.database, "SELECT count(*) FROM pg_indexes WHERE schemaname = 'public' "
                               "AND indexname IN ('finding_places_place_finding', 'findings_id_citekey')")
            if '117' in self.args.migrations and indexes != '2':
                raise ValueError('V117 indexes are missing')
            if self.args.mode == 'rehearse':
                self.data_check(self.args.next_server, self.args.database, 'started', 'data-check-after-start')
                for check in VERIFICATION:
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
            self.drop_roles()
            for database in reversed(self.owned):
                self.sql('postgres', 'DROP DATABASE ' + database)
        self.record('passed')


def live_install():
    return Path.home() / 'Applications' / 'Histmersion'


def free_memory(run=subprocess.run):
    if shutil.which('memory_pressure') is None:
        return None
    found = re.search(r'free percentage: (\d+)%', run(['memory_pressure'], capture_output=True, text=True).stdout)
    return int(found.group(1)) if found else None


def started_at(pid):
    found = subprocess.run(['ps', '-o', 'lstart=', '-p', str(pid)], capture_output=True, text=True)
    if found.returncode != 0:
        return None
    return found.stdout.strip() or None


def credential(name):
    lowered = name.lower()
    return any(fnmatch.fnmatchcase(lowered, pattern) for pattern in CREDENTIAL_NAMES)


def credential_entries(directory, names):
    return {name for name in names if credential(name)}


def credentials_in(root):
    return any(credential(name) for _, directories, files in os.walk(root) for name in directories + files)


def clone_flags():
    return ['-cR'] if sys.platform == 'darwin' else ['-R', '--reflink=auto']


def port_for(profile, fixed=CANDIDATE_PORT):
    if profile == 'session':
        port = fixed
    else:
        with socket.socket() as listener:
            listener.bind(('127.0.0.1', 0))
            port = listener.getsockname()[1]
    if port in LIVE_PORTS:
        raise ValueError('port ' + str(port) + ' belongs to the live install or the smoke test')
    with socket.socket() as listener:
        try:
            listener.bind(('127.0.0.1', port))
        except OSError:
            raise ValueError('port ' + str(port) + ' is in use: is another candidate running?') from None
    return port


def candidate_options(argv):
    parser = argparse.ArgumentParser(
        description='M12 candidate beside the live install: restore a *_test copy on 55473, then start, stop and '
                    'drop the candidate server on it, all under target/m12/<name>/')
    parser.add_argument('action', choices=('restore', 'start', 'stop', 'drop'))
    parser.add_argument('--name', required=True)
    parser.add_argument('--profile', choices=('checks', 'session'), default='checks')
    parser.add_argument('--backup', type=Path)
    parser.add_argument('--server', type=Path)
    parser.add_argument('--config', type=Path)
    parser.add_argument('--clone-from', type=Path)
    parser.add_argument('--java-home', type=Path,
                        help='the JDK a jvm candidate runs on (the isolated environment hides every other)')
    parser.add_argument('--env-file', type=Path,
                        help='KEY=VALUE lines added to the candidate\'s environment: only ' +
                             ', '.join(PASSED_PREFIXES) + '* and ' + ', '.join(sorted(PASSED_NAMES)))
    parser.add_argument('--agents', action='store_true',
                        help='the checks profile with agents on (a scripted provider only: the environment has no '
                             'provider CLI, login or key)')
    parser.add_argument('--remote', metavar='TAILNET_ADDRESS',
                        help='also listen on this Mac\'s tailnet address, for the owner on another device: every '
                             'request from the tailnet needs the owner key; Tailscale itself is not touched')
    parser.add_argument('--remote-name', action='append', default=[],
                        help='a name the tailnet gives this Mac (repeatable; default: ' + ', '.join(REMOTE_NAMES) +
                             ')')
    parser.add_argument('--pg-bin', type=Path)
    parser.add_argument('--timeout', type=int, default=3600)
    args = parser.parse_args(argv)
    if args.remote is not None:
        args.remote = tailnet_address(args.remote)
    args.remote_name = args.remote_name or list(REMOTE_NAMES)
    args.database = database_name(args.name)
    args.scratch = confined(ROOT / 'target' / 'm12' / args.database, ROOT / 'target')
    args.inputs = args.scratch
    args.fallback_database = None
    args.passed = {}
    if args.timeout <= 0:
        raise ValueError('timeout must be positive')
    if args.action in ('restore', 'start', 'drop'):
        if args.pg_bin is None:
            raise ValueError(args.action + ' needs --pg-bin')
        args.pg_bin = args.pg_bin.resolve(strict=True)
        for tool in ('psql', 'pg_restore'):
            if not os.access(args.pg_bin / tool, os.X_OK):
                raise ValueError('missing PostgreSQL executable: ' + tool)
    if args.action == 'restore':
        if args.backup is None or args.backup.is_symlink() or not args.backup.is_file():
            raise ValueError('restore needs --backup, a regular file (read in place, never written)')
        if args.scratch.exists():
            raise ValueError('scratch exists: ' + str(args.scratch) + '; drop the old copy or pick a fresh name')
    if args.action == 'start':
        if args.server is None:
            raise ValueError('start needs --server, the candidate bundle\'s bin/histmersion-server(-jvm)')
        server = args.server.resolve(strict=True)
        install = live_install().resolve()
        if server == install or install in server.parents or not os.access(server, os.X_OK):
            raise ValueError('the candidate server must be an executable outside the live install ' + str(install))
        args.server = server
        args.inputs = server.parent
        if args.config is not None and (args.config.is_symlink() or not args.config.is_file()):
            raise ValueError('--config must be a regular file; it is copied, never written')
        if args.clone_from is not None and not args.clone_from.is_dir():
            raise ValueError('--clone-from must be the data directory whose stores are cloned')
        if args.java_home is not None:
            java_home = args.java_home.resolve(strict=True)
            if java_home == install or install in java_home.parents or not os.access(java_home / 'bin/java',
                                                                                         os.X_OK):
                raise ValueError('--java-home must be a JDK (bin/java) outside the live install')
            args.java_home = java_home
        args.passed = passed_environment(args.env_file) if args.env_file is not None else {}
        if args.agents and args.profile != 'checks':
            raise ValueError('--agents belongs to the checks profile; the session profile keeps agents off')
    return args


def tailnet_address(value):
    try:
        address = ipaddress.ip_address(value)
    except ValueError:
        raise ValueError('--remote takes this Mac\'s tailnet address, not ' + value) from None
    if not any(address in network for network in TAILNET):
        raise ValueError('--remote ' + value + ' is outside the tailnet (' + ', '.join(map(str, TAILNET)) +
                         '): a candidate listens on loopback and the tailnet only')
    return str(address)


def remote_settings(address, names, port):
    hosts = list(dict.fromkeys([*names, address if ':' not in address else '[' + address + ']']))
    origins = ['http://' + host + ':' + str(port) for host in hosts]
    url = origins[0]
    environment = {'HISTMERSION_BIND': '127.0.0.1,' + address, 'HISTMERSION_PUBLIC_URL': url}
    listed = lambda values: '[' + ', '.join('"' + value + '"' for value in values) + ']'
    config = '\n'.join([
        'histmersion.auth.trusted-networks = ["127.0.0.0/8", "::1/128"]',
        'histmersion.auth.authenticated-networks = ' + listed(map(str, TAILNET)),
        'histmersion.auth.refused-networks = []',
        'histmersion.auth.proxy-networks = []',
        'histmersion.auth.hosts = ' + listed(hosts),
        'histmersion.auth.origins = ' + listed(origins),
        'histmersion.server.public-url = "' + url + '"',
    ]) + '\n'
    return environment, config, url


def passed_environment(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError('--env-file must be a regular file')
    passed = {}
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        name, separator, value = line.partition('=')
        name = name.strip()
        if not separator or not re.fullmatch(r'[A-Z_][A-Z0-9_]*', name):
            raise ValueError('--env-file line ' + str(number) + ' is not NAME=value')
        if name not in PASSED_NAMES and not name.startswith(PASSED_PREFIXES):
            raise ValueError('--env-file may not set ' + name + ': only ' + ', '.join(PASSED_PREFIXES) +
                             '* and ' + ', '.join(sorted(PASSED_NAMES)))
        passed[name] = value
    return passed


class Candidate(Rehearsal):
    def state(self):
        path = self.args.scratch / 'candidate.json'
        return json.loads(path.read_text()) if path.is_file() else None

    def save(self, state):
        (self.args.scratch / 'candidate.json').write_text(json.dumps(state, indent=2) + '\n')

    def tools(self):
        return {'PATH': str(self.args.pg_bin) + os.pathsep + '/usr/bin:/bin',
                'PGPASSFILE': str(self.args.scratch / 'no-password-file'), 'PGCONNECT_TIMEOUT': '5'}

    def memory(self):
        free = free_memory()
        if free is not None and free < MEMORY_RESERVE:
            raise ValueError('free memory is ' + str(free) + ' %, below ' + str(MEMORY_RESERVE) + ' %: wait')

    def alive(self, state):
        pid = state.get('pid')
        if not pid:
            return False
        leader = started_at(pid)
        if leader is not None:
            return leader == state.get('started')
        try:
            os.killpg(pid, 0)
        except (ProcessLookupError, PermissionError):
            return False
        return True

    def restore_copy(self):
        self.args.scratch.mkdir(parents=True)
        self.environment = self.tools()
        self.space(RESTORE_RESERVE)
        self.memory()
        if self.sql('postgres', "SELECT 1 FROM pg_database WHERE datname = '" + self.args.database + "'"):
            raise ValueError('database already exists: ' + self.args.database)
        with self.args.backup.open('rb') as backup:
            digest = hashlib.file_digest(backup, 'sha256').hexdigest()
        (self.args.scratch / 'backup.sha256').write_text(digest + '  ' + str(self.args.backup) + '\n')
        self.save({'database': self.args.database, 'backup': str(self.args.backup), 'sha256': digest,
                   'created': True, 'pid': None, 'server': None, 'port': None})
        self.sql('postgres', 'CREATE DATABASE ' + self.args.database + ' TEMPLATE template0')
        with (self.args.scratch / 'restore.log').open('wb') as log:
            subprocess.run([str(self.args.pg_bin / 'pg_restore'), '-w', '-h', '127.0.0.1', '-p', '55473',
                            '-U', 'histmersion', '-d', self.args.database, '--no-owner', '--no-privileges',
                            '--exit-on-error', '-j', '4', str(self.args.backup)], env=self.environment, check=True,
                           stdout=log, stderr=subprocess.STDOUT, timeout=self.args.timeout)
        self.history(self.args.database, HISTORY)
        self.sql(self.args.database, 'ANALYZE')
        (self.args.scratch / 'counts-restored.tsv').write_text(
            self.sql(self.args.database, "SELECT relname || E'\\t' || n_live_tup FROM pg_stat_user_tables "
                                         'ORDER BY relname') + '\n')
        self.space()
        self.record('restore:' + self.args.database)

    def profiled(self, port):
        env = self.isolated(self.args.database, 'candidate')
        url = 'http://localhost:' + str(port)
        env.update({'HISTMERSION_PORT': str(port), 'HISTMERSION_PUBLIC_URL': url, 'HISTMERSION_SERVER_URL': url})
        if self.args.java_home is not None:
            env.update({'HISTMERSION_JAVA_HOME': str(self.args.java_home), 'JAVA_HOME': str(self.args.java_home),
                        'PATH': str(self.args.java_home / 'bin') + os.pathsep + env['PATH']})
        if self.args.agents:
            env['HISTMERSION_AGENTS_ENABLED'] = 'true'
        env.update(self.args.passed)
        if self.args.config is not None:
            shutil.copyfile(self.args.config, env['HISTMERSION_CONFIG'])
        if self.args.remote is not None:
            remote, settings, _ = remote_settings(self.args.remote, self.args.remote_name, port)
            env.update(remote)
            with open(env['HISTMERSION_CONFIG'], 'a') as config:
                config.write('\n' + settings)
        return env

    def cloned(self):
        if self.args.clone_from is None:
            return
        data = Path(self.environment['HISTMERSION_DATA_DIR'])
        for store in STORES:
            source = self.args.clone_from / store
            target = data / store
            if source.is_dir() and not target.exists():
                if credentials_in(source):
                    shutil.copytree(source, target, symlinks=True, ignore=credential_entries,
                                    copy_function=self.clone_file)
                else:
                    subprocess.run(['cp', *clone_flags(), str(source), str(target)], check=True,
                                   timeout=self.args.timeout)
                self.record('clone:' + store)

    def clone_file(self, source, target):
        subprocess.run(['cp', *clone_flags(), str(source), str(target)], check=True, timeout=self.args.timeout)

    def launch(self, port):
        self.space()
        self.memory()
        log = (self.args.scratch / 'server.log').open('ab')
        process = subprocess.Popen([str(self.args.server)], cwd=self.args.scratch, env=self.environment,
                                   stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        log.close()
        deadline = time.monotonic() + self.args.timeout
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        while time.monotonic() < deadline:
            if process.poll() is not None:
                raise ValueError('the candidate exited before it was ready; see server.log')
            try:
                with opener.open('http://127.0.0.1:' + str(port) + '/api/health', timeout=1) as response:
                    if response.status == 200:
                        return process.pid
            except (OSError, urllib.error.URLError):
                pass
            threading.Event().wait(0.2)
        os.killpg(process.pid, signal.SIGTERM)
        raise ValueError('the candidate was not ready in time; stopped')

    def start_server(self):
        state = self.state()
        if state is None or not state.get('created'):
            raise ValueError('no restored copy under ' + str(self.args.scratch) + '; run restore first')
        if self.alive(state):
            raise ValueError('the candidate already runs as pid ' + str(state['pid']))
        port = port_for(self.args.profile)
        self.environment = self.profiled(port)
        self.cloned()
        if not state.get('corrected'):
            self.data_check(self.args.server, self.args.database, 'before', 'data-check')
            self.command(self.args.server, 'correct-spans', '--correct-spans')
            self.history(self.args.database, HISTORY)
            self.data_check(self.args.server, self.args.database, 'after', 'data-check-after-correction')
            state['corrected'] = True
            self.save(state)
        pid = self.launch(port)
        state.update({'pid': pid, 'started': started_at(pid), 'server': str(self.args.server), 'port': port,
                      'profile': self.args.profile})
        self.save(state)
        if not state.get('checked-started'):
            self.data_check(self.args.server, self.args.database, 'started', 'data-check-after-start')
            state['checked-started'] = True
            self.save(state)
        mcp = importlib.util.spec_from_file_location('mcp_json', ROOT / 'scripts/dev/mcp_json.py')
        module = importlib.util.module_from_spec(mcp)
        mcp.loader.exec_module(module)
        (self.args.scratch / 'mcp').mkdir(exist_ok=True)
        module.write(self.args.scratch / 'mcp', 'http://localhost:' + str(port), module.key(self.environment))
        (self.args.scratch / 'history.txt').write_text(self.sql(
            self.args.database, "SELECT version || ' ' || success FROM flyway_schema_history "
                                'ORDER BY installed_rank') + '\n')
        self.record('start:' + str(port))
        print('candidate on http://localhost:' + str(port) + ' (pid ' + str(pid) + '); MCP config in ' +
              str(self.args.scratch / 'mcp'))
        if self.args.remote is not None:
            print('from the tailnet: ' + remote_settings(self.args.remote, self.args.remote_name, port)[2] +
                  ' (the owner key is asked for on every request from there)')

    def stop_server(self):
        state = self.state()
        if state is None:
            raise ValueError('no candidate under ' + str(self.args.scratch))
        if self.alive(state):
            os.killpg(state['pid'], signal.SIGTERM)
            deadline = time.monotonic() + 60
            while self.alive(state) and time.monotonic() < deadline:
                threading.Event().wait(0.2)
            if self.alive(state):
                os.killpg(state['pid'], signal.SIGKILL)
        state['pid'] = None
        self.save(state)
        self.record('stop')

    def drop_copy(self):
        state = self.state()
        if state is None:
            raise ValueError('no candidate under ' + str(self.args.scratch))
        if self.alive(state):
            raise ValueError('the candidate still runs as pid ' + str(state['pid']) + '; stop it first')
        self.environment = self.tools()
        role = reader_role(self.args.database)
        exists = self.sql('postgres', "SELECT 1 FROM pg_database WHERE datname = '" + self.args.database + "'")
        if exists and self.sql('postgres', "SELECT 1 FROM pg_roles WHERE rolname = '" + role + "'"):
            self.sql(self.args.database, 'DROP OWNED BY ' + role)
            self.sql(self.args.database, 'DROP ROLE ' + role)
        if exists and state.get('created'):
            self.sql('postgres', 'DROP DATABASE ' + self.args.database)
        for folder in ('collection', 'candidate'):
            if (self.args.scratch / folder).exists():
                shutil.rmtree(self.args.scratch / folder)
        state.update({'created': False, 'dropped': True})
        self.save(state)
        self.record('drop')

    def run(self):
        action = self.args.action
        if action == 'restore':
            self.restore_copy()
        elif action == 'start':
            self.environment = self.tools()
            try:
                self.start_server()
            finally:
                self.environment = self.tools()
                self.drop_roles()
        elif action == 'stop':
            self.stop_server()
        else:
            self.drop_copy()


def main(argv=None):
    def interrupted(signum, frame):
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, interrupted)
    arguments = sys.argv[1:] if argv is None else argv
    try:
        if arguments[:1] == ['candidate']:
            Candidate(candidate_options(arguments[1:])).run()
            return 0
        Rehearsal(options(arguments)).run()
    except KeyboardInterrupt:
        print('rehearsal interrupted', file=sys.stderr)
        return 130
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
