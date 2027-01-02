import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import uuid


HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('rehearsal', HERE / 'rehearsal.py')
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)


class Remote(unittest.TestCase):
    def test_only_a_tailnet_address_is_listened_on(self):
        self.assertEqual(runner.tailnet_address('100.64.0.1'), '100.64.0.1')
        self.assertEqual(runner.tailnet_address('fd7a:115c:a1e0::1'), 'fd7a:115c:a1e0::1')
        for outside in ('0.0.0.0', '192.168.1.20', '127.0.0.1', '::', 'cp-m4.mjk-empire', '100.128.0.1'):
            with self.subTest(outside=outside), self.assertRaises(ValueError):
                runner.tailnet_address(outside)

    def test_the_tailnet_needs_the_key_and_the_names_and_their_pages_are_admitted(self):
        environment, config, url = runner.remote_settings('100.64.0.1', list(runner.REMOTE_NAMES), 61896)
        self.assertEqual(environment, {'HISTMERSION_BIND': '127.0.0.1,100.64.0.1',
                                       'HISTMERSION_PUBLIC_URL': 'http://cp-m4.mjk-empire:61896'})
        self.assertEqual(url, 'http://cp-m4.mjk-empire:61896')
        lines = config.splitlines()
        self.assertIn('histmersion.auth.trusted-networks = ["127.0.0.0/8", "::1/128"]', lines)
        self.assertIn('histmersion.auth.authenticated-networks = ["100.64.0.0/10", "fd7a:115c:a1e0::/48"]', lines)
        self.assertIn('histmersion.auth.proxy-networks = []', lines)
        self.assertIn('histmersion.auth.hosts = ["cp-m4.mjk-empire", "macbook-chili-piper.taila0b104.ts.net", '
                      '"100.64.0.1"]', lines)
        self.assertIn('histmersion.auth.origins = ["http://cp-m4.mjk-empire:61896", '
                      '"http://macbook-chili-piper.taila0b104.ts.net:61896", "http://100.64.0.1:61896"]', lines)
        self.assertNotIn('100.64.0.0/10', next(line for line in lines if 'trusted-networks' in line))
        _, bracketed, _ = runner.remote_settings('fd7a:115c:a1e0::1', ['cp-m4.mjk-empire'], 18800)
        self.assertIn('"http://[fd7a:115c:a1e0::1]:18800"', bracketed)

    def test_remote_is_refused_before_anything_starts_when_the_address_is_not_the_tailnet(self):
        with self.assertRaisesRegex(ValueError, 'outside the tailnet'):
            runner.candidate_options(['stop', '--name', 'x_test', '--remote', '0.0.0.0'])


class Guards(unittest.TestCase):
    def test_database_names(self):
        for value in ('live', 'x_test;drop database x', 'x_test?host=live',
                      'postgres', 'X_test', 'x' * 64 + '_test', 'x_test/../live'):
            with self.subTest(value=value), self.assertRaises(ValueError):
                runner.database_name(value)
        self.assertEqual(runner.database_name('m12_fixture_test'), 'm12_fixture_test')

    def test_tables_a_migration_writes(self):
        sql = ('CREATE TABLE IF NOT EXISTS public.source_places (id int);\n'
               'update approvals SET proposal = proposal;\nALTER TABLE ONLY "agent_managers" ADD CHECK (true);\n'
               'INSERT INTO source_place_labels SELECT 1;\nCREATE INDEX findings_x ON findings (id);')
        self.assertEqual(runner.written_tables(sql),
                         {'source_places', 'approvals', 'agent_managers', 'source_place_labels'})
        self.assertEqual(runner.written_tables('SELECT 1 FROM sources'), frozenset())

    def test_the_repository_migrations_after_v116_are_pending(self):
        pending = runner.pending_tables()
        self.assertIn('approvals', pending)
        self.assertIn('source_places', pending)
        self.assertNotIn('flyway_schema_history', pending)

    def test_judged_admits_what_a_pending_migration_fixes_only_before_the_start(self):
        def report(problems, status, stage, pending=frozenset({'approvals', 'source_places'})):
            (runner.ROOT / 'target').mkdir(exist_ok=True)
            with tempfile.TemporaryDirectory(dir=runner.ROOT / 'target') as temporary:
                path = Path(temporary) / 'report.json'
                path.write_text(json.dumps({'problems': problems}))
                return runner.judged(path, status, stage, pending)
        span = {'kind': 'CorrectableSpan', 'table': 'places'}
        refused = {'kind': 'Refused', 'table': 'approvals'}
        missing = {'kind': 'Missing', 'table': 'source_places'}
        stray = {'kind': 'Refused', 'table': 'sources'}
        report([span, refused, missing], 2, 'before')
        report([refused, missing], 2, 'after')
        report([], 0, 'after')
        report([], 0, 'started')
        for problems, status, stage in (([stray], 2, 'before'), ([span], 2, 'after'), ([stray], 2, 'after'),
                                        ([refused], 2, 'started'), ([], 3, 'after'), ([refused], 0, 'after')):
            with self.subTest(problems=problems, stage=stage), self.assertRaises(ValueError):
                report(problems, status, stage)
        with self.assertRaises(ValueError):
            report([refused], 2, 'before', frozenset())

    def test_paths_and_symlinks(self):
        (runner.ROOT / 'target').mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=runner.ROOT / 'target') as temporary:
            root = Path(temporary)
            link = root / 'link'
            link.symlink_to(root.parent, target_is_directory=True)
            for path in (root, root / '../live', link / 'live'):
                with self.subTest(path=path), self.assertRaises(ValueError):
                    runner.confined(path, root)

    def test_credential_names(self):
        for name in ('auth.json', '.credentials.json', 'Credentials.json', 'secrets.conf', 'owner.key', '.env',
                     'id_ed25519', '.codex', 'claude', 'session.token'):
            with self.subTest(name=name):
                self.assertTrue(runner.credential(name))
        for name in ('original.pdf', 'tokenization.pdf', 'secretary-letters.pdf', 'keys.tsv', 'places.lpf.json'):
            with self.subTest(name=name):
                self.assertFalse(runner.credential(name))

    def test_the_clone_leaves_the_agents_store_and_credentials_behind(self):
        (runner.ROOT / 'target').mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=runner.ROOT / 'target') as temporary:
            root = Path(temporary)
            live = root / 'live'
            for path, text in (('uploads/original.pdf', 'owner original'), ('uploads/a/tokenization.pdf', 'paper'),
                               ('uploads/a/.env', 'KEY=1'), ('bundles/codex/auth.json', '{}'),
                               ('bundles/one.hmx', 'bundle'), ('gazetteer/seed.json', '{}'),
                               ('agents/codex/auth.json', '{}'), ('agents/claude/.credentials.json', '{}'),
                               ('agents/state.json', '{}')):
                (live / path).parent.mkdir(parents=True, exist_ok=True)
                (live / path).write_text(text)
            data = root / 'scratch/data'
            data.mkdir(parents=True)
            rehearsal = runner.Candidate(SimpleNamespace(scratch=root / 'scratch', clone_from=live, timeout=30))
            rehearsal.environment = {'HISTMERSION_DATA_DIR': str(data)}
            rehearsal.cloned()
            cloned = sorted(str(path.relative_to(data)) for path in data.rglob('*') if path.is_file())
            self.assertEqual(cloned, ['bundles/one.hmx', 'gazetteer/seed.json', 'uploads/a/tokenization.pdf',
                                      'uploads/original.pdf'])
            self.assertEqual((data / 'uploads/original.pdf').read_text(), 'owner original')
            self.assertEqual(rehearsal.steps, ['clone:uploads', 'clone:gazetteer', 'clone:bundles'])

    def test_disk_reserve_refuses_before_restore(self):
        rehearsal = runner.Rehearsal(SimpleNamespace(scratch=runner.ROOT))
        with patch.object(runner.shutil, 'disk_usage', return_value=SimpleNamespace(free=10 * 1024 ** 3 - 1)):
            with self.assertRaisesRegex(ValueError, '10 GiB'):
                rehearsal.space()
        with patch.object(runner.shutil, 'disk_usage', return_value=SimpleNamespace(free=10 * 1024 ** 3)):
            rehearsal.space()


class FixtureDatabase(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pg = Path(os.environ['M12_TEST_PG_BIN']).resolve()
        cls.pg_env = {'PATH': str(cls.pg) + ':/usr/bin:/bin',
                      'PGPASSFILE': str(runner.ROOT / 'target/no-m12-password-file'),
                      'PGCONNECT_TIMEOUT': '5'}
        cls.sql('postgres', 'SELECT 1')

    @classmethod
    def sql(cls, database, statement):
        return subprocess.check_output(
            [str(cls.pg / 'psql'), '-X', '-w', '-h', '127.0.0.1', '-p', '55473',
             '-U', 'histmersion', '-d', database, '-At', '-v', 'ON_ERROR_STOP=1',
             '-c', statement], env=cls.pg_env, text=True).strip()

    def setUp(self):
        (runner.ROOT / 'target').mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=runner.ROOT / 'target')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.inputs = self.root / 'inputs'
        self.inputs.mkdir()
        self.database = 'm12_' + uuid.uuid4().hex + '_test'
        self.source = 'm12_' + uuid.uuid4().hex + '_test'
        self.fallback = 'm12_' + uuid.uuid4().hex + '_test'
        self.sql('postgres', 'CREATE DATABASE ' + self.source + ' TEMPLATE template0')
        self.addCleanup(self.sql, 'postgres', 'DROP DATABASE ' + self.source)
        self.sql(self.source, "CREATE TABLE flyway_schema_history (installed_rank int PRIMARY KEY, "
                 "version text, success boolean); CREATE TABLE spans (id int PRIMARY KEY, period int8range); "
                 "INSERT INTO spans VALUES (1, '[0,5)'), (2, '[-30,1)'), (3, '[-14000001,-200)'); "
                 "CREATE TABLE findings (id int PRIMARY KEY, citekey text); "
                 "CREATE TABLE finding_places (place_id text, finding_id int); "
                 "CREATE TABLE owner_edits (value text PRIMARY KEY);")
        for rank, version in enumerate(runner.HISTORY, 1):
            self.sql(self.source, "INSERT INTO flyway_schema_history VALUES (" + str(rank) +
                     ", '" + version + "', true)")
        subprocess.run([str(self.pg / 'pg_dump'), '-w', '-h', '127.0.0.1', '-p', '55473',
                        '-U', 'histmersion', '-d', self.source, '-Fc', '-f',
                        str(self.inputs / 'fixture.dump')], env=self.pg_env, check=True)
        for server in ('next-server', 'old-server'):
            shutil.copyfile(HERE / 'fixtures/server.py', self.inputs / server)
            (self.inputs / server).chmod(0o700)
        shutil.copyfile(runner.ROOT / 'modules/library/infra/src/main/resources/db/migration/'
                        'V117__library_placed_finding_indexes.sql', self.inputs / 'v117.sql')
        for check in set(runner.VERIFICATION + runner.ROLLBACK):
            shutil.copyfile(HERE / 'fixtures/check.py', self.inputs / check)
            (self.inputs / check).chmod(0o700)
        self.migrations(('V109__schema.sql', 'V110__problems_as_entries.sql', 'V111__structured_log.sql',
                         'V112__acquire_attempts.sql', 'V113__queue_creator_actor.sql',
                         'V115__record_creators.sql', 'V116__record_creators_required.sql',
                         'V117__library_placed_finding_indexes.sql'))

    def migrations(self, names):
        (self.inputs / 'migrations.txt').write_text('\n'.join(names) + '\n')

    def arguments(self, mode='rehearse'):
        names = runner.VERIFICATION if mode == 'rehearse' else runner.ROLLBACK
        (self.inputs / 'checks.json').write_text(json.dumps({key: key for key in names}))
        args = ['--inputs', str(self.inputs), '--scratch', str(self.root / 'run'),
                '--database', self.database, '--backup', 'fixture.dump',
                '--next-server', 'next-server', '--checks', 'checks.json',
                '--pg-bin', str(self.pg), '--timeout', '15']
        if mode == 'rollback':
            args += ['--old-server', 'old-server', '--fallback-database', self.fallback]
        else:
            args += ['--migrations', 'migrations.txt']
        return args

    def invoke(self, mode='rehearse', args=None):
        wrapper = 'rehearse.sh' if mode == 'rehearse' else 'rollback-rehearse.sh'
        env = dict(os.environ, HISTMERSION_TOKEN='fixture-poison', PGSERVICE='live',
                   HISTMERSION_HOME='/live', HISTMERSION_DB_URL='jdbc:postgresql://live/live',
                   HISTMERSION_DATA_DIR='/live')
        return subprocess.run(['bash', str(HERE / wrapper), *(args or self.arguments(mode))],
                              env=env, text=True, capture_output=True, timeout=60)

    def assert_clean(self):
        for database in (self.database, self.fallback):
            self.assertEqual(self.sql('postgres', "SELECT count(*) FROM pg_database WHERE datname = '" +
                                      database + "'"), '0')
            self.assertEqual(self.sql('postgres', "SELECT count(*) FROM pg_roles WHERE rolname = '" +
                                      runner.reader_role(database) + "'"), '0')

    def test_rehearsal_restores_corrects_migrates_and_checks(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)
        steps = json.loads((self.root / 'run/steps.json').read_text())
        self.assertEqual(steps, ['restore:' + self.database, 'data-check', 'correct-spans',
                                'data-check-after-correction', 'next-start', 'data-check-after-start',
                                *runner.VERIFICATION, 'passed'])
        before = json.loads((self.root / 'run/data-check.json').read_text())
        self.assertEqual([problem['key'] for problem in before['problems']], ['1', '2', '3'])
        after = json.loads((self.root / 'run/data-check-after-correction.json').read_text())
        self.assertEqual(after['problems'], [])
        self.assert_clean()

    def test_a_data_check_refusal_other_than_a_span_stops_the_rehearsal(self):
        (self.inputs / 'refused-row').touch()
        result = self.invoke()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('more than correctable spans: Refused', result.stderr)
        self.assertNotIn('correct-spans', json.loads((self.root / 'run/steps.json').read_text()))
        self.assert_clean()

    def test_the_history_must_equal_the_candidates_migration_list(self):
        self.migrations((*('V' + version + '__m.sql' for version in runner.HISTORY), 'V117__m.sql', 'V118__m.sql'))
        result = self.invoke()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('unexpected Flyway history', result.stderr)
        self.assert_clean()

    def test_a_migration_list_must_begin_with_the_adopted_history(self):
        for names in (('V109__a.sql', 'V117__b.sql'), ('V109__a.sql', 'not a migration'),
                      tuple('V' + version + '__m.sql' for version in reversed(runner.HISTORY))):
            with self.subTest(names=names), self.assertRaises(ValueError):
                runner.migration_versions('\n'.join(names))
        self.assertEqual(runner.migration_versions('\n'.join(
            'V' + version + '__m.sql' for version in (*runner.HISTORY, '117', '118'))), (*runner.HISTORY, '117', '118'))

    def test_rollback_keeps_writes_and_spans_then_recovers_fresh(self):
        result = self.invoke('rollback')
        self.assertEqual(result.returncode, 0, result.stderr)
        steps = json.loads((self.root / 'run/steps.json').read_text())
        self.assertIn('undo-v117', steps)
        self.assertIn('fallback-start', steps)
        self.assertEqual(steps[-1], 'passed')
        self.assert_clean()

    def test_check_failure_cleans_database_and_never_reports_pass(self):
        (self.inputs / 'fail-stores').touch()
        result = self.invoke()
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn('passed', json.loads((self.root / 'run/steps.json').read_text()))
        self.assert_clean()

    def test_existing_database_is_untouched(self):
        args = self.arguments()
        args[args.index('--database') + 1] = self.source
        result = self.invoke(args=args)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('already exists', result.stderr)
        self.assertEqual(self.sql(self.source, 'SELECT count(*) FROM spans'), '3')

    def test_missing_check_fails_before_creating_scratch(self):
        args = self.arguments()
        (self.inputs / 'checks.json').write_text('{}')
        result = self.invoke(args=args)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / 'run').exists())
        self.assert_clean()

    def test_v117_rollback_is_atomic_when_an_index_is_missing(self):
        self.sql(self.source, "CREATE INDEX finding_places_place_finding ON finding_places (place_id); "
                 "INSERT INTO flyway_schema_history VALUES (8, '117', true)")
        with self.assertRaises(subprocess.CalledProcessError):
            self.sql(self.source, runner.UNDO)
        self.assertEqual(self.sql(self.source, "SELECT count(*) FROM pg_indexes WHERE "
                                  "indexname = 'finding_places_place_finding'"), '1')
        self.assertEqual(self.sql(self.source, "SELECT count(*) FROM flyway_schema_history "
                                  "WHERE version = '117'"), '1')

    def test_symlinked_inputs_and_bad_fallback_are_refused(self):
        args = self.arguments('rollback')
        args[args.index('--fallback-database') + 1] = 'histmersion'
        result = self.invoke('rollback', args)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / 'run').exists())
        args = self.arguments()
        (self.inputs / 'live-link').symlink_to(self.root.parent)
        result = self.invoke(args=args)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('symlinks', result.stderr)
        self.assertFalse((self.root / 'run').exists())
        self.assert_clean()

    def candidate(self, *args):
        env = dict(os.environ, HISTMERSION_TOKEN='fixture-poison', PGSERVICE='live',
                   HISTMERSION_DB_URL='jdbc:postgresql://live/live', HISTMERSION_DATA_DIR='/live')
        return subprocess.run(['bash', str(HERE / 'candidate.sh'), *args, '--name', self.database],
                              env=env, text=True, capture_output=True, timeout=120)

    def test_candidate_restores_corrects_starts_stops_and_drops(self):
        scratch = runner.ROOT / 'target/m12' / self.database
        self.addCleanup(shutil.rmtree, scratch, True)
        live = self.root / 'live-data'
        (live / 'uploads').mkdir(parents=True)
        (live / 'uploads/original.pdf').write_text('owner original')
        config = self.root / 'histmersion.conf'
        config.write_text('histmersion.ui.title = "owner"\n')
        pg = ['--pg-bin', str(self.pg)]
        restored = self.candidate('restore', '--backup', str(self.inputs / 'fixture.dump'), *pg)
        self.assertEqual(restored.returncode, 0, restored.stderr)
        self.assertEqual(self.sql(self.database, 'SELECT count(*) FROM spans'), '3')
        again = self.candidate('restore', '--backup', str(self.inputs / 'fixture.dump'), *pg)
        self.assertNotEqual(again.returncode, 0)
        self.assertIn('scratch exists', again.stderr)
        started = self.candidate('start', '--server', str(self.inputs / 'next-server'), '--config', str(config),
                                 '--clone-from', str(live), '--timeout', '30', *pg)
        self.assertEqual(started.returncode, 0, started.stderr)
        state = json.loads((scratch / 'candidate.json').read_text())
        self.assertTrue(state['corrected'])
        self.assertTrue(state['checked-started'])
        self.assertEqual(self.sql('postgres', "SELECT count(*) FROM pg_roles WHERE rolname = '" +
                                  runner.reader_role(self.database) + "'"), '0')
        self.assertIn('data-check-after-start', json.loads((scratch / 'steps.json').read_text()))
        self.assertNotIn(state['port'], runner.LIVE_PORTS)
        self.assertEqual(self.sql(self.database, 'SELECT period::text FROM spans ORDER BY id'),
                         '[1,5)\n[-30,0)\n[-10000000,-200)')
        clone = scratch / 'collection/data/uploads/original.pdf'
        self.assertEqual(clone.read_text(), 'owner original')
        self.assertEqual((scratch / 'candidate/histmersion.conf').read_text(), config.read_text())
        mcp = json.loads((scratch / 'mcp/.mcp.json').read_text())
        self.assertIn(str(state['port']), mcp['mcpServers']['histmersion']['url'])
        self.assertEqual(mcp['mcpServers']['histmersion']['headers'],
                         {'Authorization': 'Bearer fixture-mcp-key'})
        refused = self.candidate('drop', *pg)
        self.assertNotEqual(refused.returncode, 0)
        self.assertIn('still runs', refused.stderr)
        stopped = self.candidate('stop')
        self.assertEqual(stopped.returncode, 0, stopped.stderr)
        dropped = self.candidate('drop', *pg)
        self.assertEqual(dropped.returncode, 0, dropped.stderr)
        self.assert_clean()
        self.assertEqual((live / 'uploads/original.pdf').read_text(), 'owner original')
        self.assertFalse((scratch / 'collection').exists())
        self.assertTrue((scratch / 'data-check.json').is_file())

    def test_a_jvm_candidate_starts_on_its_java_home_and_stops_by_its_process_group(self):
        scratch = runner.ROOT / 'target/m12' / self.database
        self.addCleanup(shutil.rmtree, scratch, True)
        self.addCleanup(self.sql, 'postgres', 'DROP DATABASE IF EXISTS ' + self.database)
        shutil.copyfile(HERE / 'fixtures/server.py', self.inputs / 'next-server')
        java = self.inputs / 'jdk/bin/java'
        java.parent.mkdir(parents=True)
        java.write_text('#!/bin/sh\nexec python3 "$@"\n')
        java.chmod(0o700)
        launcher = self.inputs / 'histmersion-server'
        launcher.write_text('#!/bin/sh\n[ "$HISTMERSION_PLUGIN_SECRET_FIXTURE" = dummy ] || exit 9\n'
                            'exec "$HISTMERSION_JAVA_HOME/bin/java" "' + str(self.inputs / 'next-server') +
                            '" "$@"\n')
        launcher.chmod(0o700)
        passed = self.root / 'scratch.env'
        passed.write_text('# the scratch plugin keys\nHISTMERSION_PLUGIN_SECRET_FIXTURE=dummy\n')
        pg = ['--pg-bin', str(self.pg)]
        self.assertEqual(self.candidate('restore', '--backup', str(self.inputs / 'fixture.dump'), *pg).returncode, 0)
        without = self.candidate('start', '--server', str(launcher), '--timeout', '30', *pg)
        self.assertNotEqual(without.returncode, 0)
        started = self.candidate('start', '--server', str(launcher), '--java-home', str(self.inputs / 'jdk'),
                                 '--env-file', str(passed), '--timeout', '30', *pg)
        self.assertEqual(started.returncode, 0, started.stderr)
        state = json.loads((scratch / 'candidate.json').read_text())
        command = subprocess.run(['ps', '-o', 'command=', '-p', str(state['pid'])], capture_output=True, text=True)
        self.assertNotIn(str(launcher), command.stdout)
        again = self.candidate('start', '--server', str(launcher), '--java-home', str(self.inputs / 'jdk'),
                               '--env-file', str(passed), '--timeout', '30', *pg)
        self.assertIn('already runs', again.stderr)
        stopped = self.candidate('stop')
        self.assertEqual(stopped.returncode, 0, stopped.stderr)
        self.assertIsNone(runner.started_at(state['pid']))
        self.assertEqual(self.candidate('drop', *pg).returncode, 0)
        self.assert_clean()

    def test_the_env_file_passes_only_plugin_keys_and_jvm_options(self):
        passed = self.root / 'scratch.env'
        passed.write_text('HISTMERSION_PLUGIN_SECRET_A=x=y\n\nHISTMERSION_JVM_OPTS=-Xmx2g\n')
        self.assertEqual(runner.passed_environment(passed),
                         {'HISTMERSION_PLUGIN_SECRET_A': 'x=y', 'HISTMERSION_JVM_OPTS': '-Xmx2g'})
        for line in ('HISTMERSION_DB_URL=jdbc:postgresql://127.0.0.1:5433/histmersion', 'HOME=/Users/owner',
                     'HISTMERSION_AGENTS_ENABLED=true', 'not a variable'):
            with self.subTest(line=line):
                passed.write_text(line + '\n')
                with self.assertRaises(ValueError):
                    runner.passed_environment(passed)
        with self.assertRaisesRegex(ValueError, 'checks profile'):
            runner.candidate_options(['start', '--name', self.database, '--server', str(self.inputs / 'next-server'),
                                      '--profile', 'session', '--agents', '--pg-bin', str(self.pg)])

    def test_candidate_guards_its_server_port_and_resources(self):
        with patch.object(runner.Path, 'home', return_value=self.root):
            installed = self.root / 'Applications/Histmersion/bin/histmersion-server'
            installed.parent.mkdir(parents=True)
            shutil.copyfile(HERE / 'fixtures/server.py', installed)
            installed.chmod(0o700)
            with self.assertRaisesRegex(ValueError, 'outside the live install'):
                runner.candidate_options(['start', '--name', self.database, '--server', str(installed),
                                          '--pg-bin', str(self.pg)])
        with self.assertRaisesRegex(ValueError, 'live install or the smoke test'):
            runner.port_for('session', fixed=8000)
        with patch.object(runner, 'free_memory', return_value=24):
            candidate = runner.Candidate(SimpleNamespace(scratch=self.root))
            with self.assertRaisesRegex(ValueError, 'below 25'):
                candidate.memory()
        with patch.object(runner.shutil, 'disk_usage', return_value=SimpleNamespace(free=40 * 1024 ** 3 - 1)):
            with self.assertRaisesRegex(ValueError, '40 GiB'):
                runner.Candidate(SimpleNamespace(scratch=self.root)).space(runner.RESTORE_RESERVE)
        for name in ('histmersion', 'live_db'):
            with self.subTest(name=name), self.assertRaises(ValueError):
                runner.candidate_options(['stop', '--name', name])

    def test_bad_paths_and_database_fail_before_connecting(self):
        for flag, value in (('--database', 'histmersion'), ('--backup', '/live/backup.dump'),
                            ('--next-server', '/live/bin/histmersion-server'),
                            ('--scratch', '/live/data'), ('--database', 'x_test?port=5432')):
            args = self.arguments()
            args[args.index(flag) + 1] = value
            result = self.invoke(args=args)
            self.assertNotEqual(result.returncode, 0, flag)
            self.assertFalse((self.root / 'run').exists())
        self.assert_clean()


if __name__ == '__main__':
    unittest.main()
