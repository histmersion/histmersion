import argparse
import contextlib
import hashlib
import http.server
import importlib.util
import json
import os
import pathlib
import re
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request


spec = importlib.util.spec_from_file_location('tiles', pathlib.Path(__file__).with_name('tiles-read-equivalence.py'))
tiles = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tiles)


def canonical(value):
    if isinstance(value, dict):
        return {key: ('TS' if key in ('createdAt', 'updatedAt', 'fetchedAt', 'retrievedAt') and isinstance(item, str)
                      and re.fullmatch(r'\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}(?::?\d{2})?)?', item)
                      else canonical(item)) for key, item in value.items()}
    if isinstance(value, list):
        return [canonical(item) for item in value]
    if isinstance(value, str) and re.fullmatch(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', value, re.I):
        return 'UUID'
    return value


def differing_paths(left, right, path=''):
    if type(left) is type(right) and isinstance(left, dict):
        return [found for key in sorted(left.keys() | right.keys())
                for found in ([path + '/' + key] if key not in left or key not in right
                              else differing_paths(left[key], right[key], path + '/' + key))]
    if type(left) is type(right) and isinstance(left, list) and len(left) == len(right):
        return [found for index, (a, b) in enumerate(zip(left, right))
                for found in differing_paths(a, b, path + '/' + str(index))]
    return [] if tiles.events.Equivalence.same(left, right) else [path]


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, separators=(',', ':')).encode()).hexdigest()


class Copies(tiles.Tiles):
    names = {side: 'histmersion_m6copy_' + side + '_test' for side in ('master', 'next')}

    def samples(self):
        return [], {}

    def restore(self):
        if not self.args.smoke:
            return super().restore()
        if self.scratch.exists():
            raise RuntimeError('the smoke scratch already exists')
        self.scratch.mkdir(parents=True)
        self.scratch_owned = True
        for database in self.names.values():
            if self.sql("SELECT datname FROM pg_database WHERE datname='" + database + "'", 'postgres').strip():
                raise RuntimeError('a requested smoke copy already exists')
            self.sql('CREATE DATABASE ' + database, 'postgres')
            self.created.add(database)

    def server_command(self, side):
        command, env = super().server_command(side)
        env.pop('HISTMERSION_UI_MAP_TILES_MAX_ZOOM', None)
        if side == 'master':
            for name, path in (('GVP_URL', '/GVP-VOTW'), ('WIKIDATA_SPARQL', '/sparql'), ('WIKIDATA_API', '/wbgetentities')):
                env['HISTMERSION_EVENTS_' + name] = self.upstream + path
            return command, env
        env = {key: value for key, value in env.items() if not key.startswith('HISTMERSION_')}
        classpath = self.runtime_classpath(self.args.classpath_file) + os.pathsep + str(self.root / 'modules/plugins/events/src/test/resources')
        return [str(self.args.java), '-Xmx2g', '-cp', classpath,
                'com.histmersion.server.copyCatalogueServer', self.names['next'], str(self.args.next_port)], env

    def request(self, side, path, body=None, method=None):
        port = self.args.master_port if side == 'master' else self.args.next_port
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request('http://127.0.0.1:' + str(port) + path, data=data, method=method,
                                         headers={'Content-Type': 'application/json'})
        try:
            answer = urllib.request.urlopen(request, timeout=self.args.timeout)
        except urllib.error.HTTPError as error:
            answer = error
        with answer:
            raw = answer.read().decode()
            try:
                body = json.loads(raw)
            except json.JSONDecodeError:
                body = raw
            return dict(status=answer.status, body=body)

    def import_report(self, side, body):
        started = self.request(side, '/api/events/import', body)
        if started['status'] != (202 if side == 'master' else 200):
            raise RuntimeError(side + ' import refused: ' + json.dumps(started))
        self.start_codes.append(dict(side=side, provider=body['provider'], status=started['status']))
        if side == 'next':
            self.next_process.stdin.write('drain\n')
            self.next_process.stdin.flush()
        identifier = started['body']['id']
        deadline = time.monotonic() + self.args.timeout
        while time.monotonic() < deadline:
            answer = self.request(side, '/api/jobs/' + identifier)
            if answer['status'] != 200:
                raise RuntimeError('job read refused')
            if answer['body']['status'] == 'done':
                return answer['body']['detail']['eventImport']
            if answer['body']['status'] in ('failed', 'cancelled'):
                raise RuntimeError(side + ' import did not complete: ' + json.dumps(answer))
            time.sleep(.1)
        raise TimeoutError(side + ' import deadline exceeded')

    def compare(self):
        checks = []
        self.start_codes = []
        name_evidence = {}

        def checkpoint(completed=False):
            report = dict(backup=None if self.args.smoke else self.args.backup.name, smoke=self.args.smoke,
                          completed=completed, checks=checks, job_start_statuses=self.start_codes,
                          name_evidence=name_evidence, equal=all(check['equal'] for check in checks),
                          cleanup='performed by finally')
            self.write_report(report)
            return report

        checkpoint()

        def compared(name, answers):
            before, after = [canonical(answers[side]) for side in ('master', 'next')]
            statuses = {side: answer['status'] for side, answer in answers.items()
                        if isinstance(answer, dict) and 'status' in answer}
            successful = all(200 <= status < 300 for status in statuses.values())
            equal = successful and tiles.events.Equivalence.same(before, after)
            checks.append(dict(check=name, equal=equal, differing_paths=differing_paths(before, after),
                               statuses=statuses, master_sha256=digest(before), next_sha256=digest(after)))
            checkpoint()
            if not equal:
                (self.scratch / (name + '-difference.json')).write_text(json.dumps(answers, indent=2) + '\n')

        for provider, window in (('gvp', (-2000, -1000)), ('wikidata', (-100, -1))):
            request = {'provider': provider, 'from': window[0], 'to': window[1], 'limit': 2, 'refresh': True, 'dryRun': False}
            compared(provider + '-import', {side: self.import_report(side, request) for side in ('master', 'next')})
        targets = {}
        for side in ('master', 'next'):
            self.database = self.names[side]
            stored = self.rows("SELECT event_id FROM event_catalogue WHERE provider='gvp' AND provider_id='13879' ORDER BY event_id COLLATE \"C\"")
            if len(stored) != 1:
                raise RuntimeError(side + ' lacks a unique imported GVP record')
            targets[side] = stored[0]['event_id']
        compared('imported-event-id', targets)
        compared('patch-imported', {side: self.request(side, '/api/events/' + urllib.parse.quote(targets[side], safe=''),
                 {'label': 'M6 copy proof eruption', 'description': 'M6 copy proof edit'}, 'PATCH')
                 for side in ('master', 'next')})
        for side in ('master', 'next'):
            self.database = self.names[side]
            values = self.rows("SELECT id, names FROM events WHERE wikidata IN ('Q131386','Q280868') ORDER BY id COLLATE \"C\"")
            alias = any('Siege of Alesia' in row['names'] for row in values)
            name_evidence[side] = dict(rows=len(values), enriched_alias=alias)
            if not values or not alias:
                raise RuntimeError(side + ' lacks the expected enriched Wikidata alias')
            if side == 'master':
                master_names = values
            else:
                compared('wikidata-names', dict(master=master_names, next=values))
        self.database = self.names['master']
        selected = self.rows("""SELECT p.id FROM places p JOIN finding_places fp ON fp.place_id=p.id
            WHERE p.import_source IS NULL AND p.kind='site' AND NOT EXISTS
              (SELECT 1 FROM place_overrides o WHERE o.place_id=p.id)
            GROUP BY p.id ORDER BY count(*) DESC,p.id COLLATE "C" LIMIT 1""")
        if not selected and not self.args.smoke:
            raise RuntimeError('the restored corpus lacks a curated site with findings')
        if selected:
            path = '/api/places/' + urllib.parse.quote(selected[0]['id'], safe='')
            compared('override-period', {side: self.request(side, path + '/override',
                     {'periodStart': -9999999, 'periodEnd': -9999998, 'reason': 'M6 copy proof'})
                     for side in ('master', 'next')})
            compared('override-reset', {side: self.request(side, path + '/override', {'reset': True})
                     for side in ('master', 'next')})
        report = checkpoint(completed=True)
        return int(not report['equal'])

    def run(self):
        self.runtime_classpath(self.args.classpath_file)
        root = self.root

        class Fixture(http.server.BaseHTTPRequestHandler):
            def do_GET(handler):
                if handler.path.startswith('/GVP-VOTW'):
                    path = root / 'modules/server/src/test/resources/events/gvp.json'
                elif handler.path.startswith('/wbgetentities'):
                    path = root / 'modules/server/src/test/resources/events/copy-names.json'
                else:
                    path = root / 'modules/plugins/events/src/test/resources/events/wikidata_siege.json'
                body = path.read_bytes()
                handler.send_response(200)
                handler.send_header('Content-Type', 'application/json')
                handler.send_header('Content-Length', str(len(body)))
                handler.end_headers()
                handler.wfile.write(body)

            def log_message(handler, format, *args):
                pass

        server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Fixture)
        self.upstream = 'http://127.0.0.1:' + str(server.server_port)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        processes = []
        try:
            self.restore()
            with contextlib.ExitStack() as stack:
                for side in ('master', 'next'):
                    command, env = self.server_command(side)
                    log = stack.enter_context((self.scratch / (side + '.log')).open('w'))
                    process = subprocess.Popen(command, env=env, stdin=subprocess.PIPE, text=True, stdout=log, stderr=subprocess.STDOUT)
                    processes.append(process)
                    if side == 'next':
                        self.next_process = process
                deadline = time.monotonic() + self.args.startup_timeout
                while True:
                    if any(process.poll() is not None for process in processes):
                        raise RuntimeError('a copy server exited during startup')
                    try:
                        if all(self.request(side, '/api/events/catalogues')['status'] == 200 for side in ('master', 'next')):
                            break
                    except urllib.error.URLError:
                        pass
                    if time.monotonic() >= deadline:
                        raise TimeoutError('copy server startup deadline exceeded')
                    time.sleep(.25)
                return self.compare()
        except BaseException:
            for side in ('master', 'next'):
                log = self.scratch / (side + '.log')
                if log.exists():
                    print(side + ' log tail:\n' + log.read_text()[-8000:], flush=True)
            raise
        finally:
            for process in processes:
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=30)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=30)
            server.shutdown()
            server.server_close()
            thread.join(timeout=5)
            self.drop()


def main():
    root = pathlib.Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description='M6 writes on two restored *_test copies on 55473, dropped afterwards')
    for name in ('backup', 'pg-bin', 'classpath-file', 'java'):
        parser.add_argument('--' + name, type=pathlib.Path, required=True)
    parser.add_argument('--report', type=pathlib.Path, default=root / 'target/close-m6/copy-writes.json')
    parser.add_argument('--scratch', type=pathlib.Path, default=root / 'target/close-m6/copy-writes')
    parser.add_argument('--master-server', type=pathlib.Path, default=pathlib.Path.home() / 'Applications/Histmersion/bin/histmersion-server')
    parser.add_argument('--coursier-cache', type=pathlib.Path, default=pathlib.Path.home() / 'Library/Caches/Coursier/v1')
    parser.add_argument('--master-port', type=int, default=18484)
    parser.add_argument('--next-port', type=int, default=18485)
    parser.add_argument('--minimum-free-gb', type=int, default=40)
    parser.add_argument('--timeout', type=int, default=300)
    parser.add_argument('--startup-timeout', type=int, default=180)
    parser.add_argument('--smoke', action='store_true', help='exercise the harness on empty scratch databases before a full restore')
    parser.add_argument('--profile-sql', action='store_true', help='log slow plans only for the owned test copies')
    args = parser.parse_args()
    if args.minimum_free_gb < 40:
        parser.error('restored-copy runs require at least 40 GB free')
    if root / 'target' not in args.report.resolve().parents or args.report.resolve().is_relative_to(args.scratch.resolve()):
        parser.error('the report must stay in target/ outside scratch')
    if args.master_port == args.next_port or not all(1024 <= p <= 65535 and p not in (5432, 55473, 55573) for p in (args.master_port, args.next_port)):
        parser.error('use distinct unprivileged HTTP ports separate from database ports')
    args.probe_only = args.sites_only = False
    args.template_copy = True
    return Copies(args).run()


if __name__ == '__main__':
    raise SystemExit(main())
