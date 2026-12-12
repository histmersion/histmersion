#!/usr/bin/env python3
import argparse
import collections
import contextlib
import difflib
import json
import os
import pathlib
import re
import shlex
import shutil
import signal
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request


class Equivalence:
    database = 'histmersion_m2personal_test'
    tables = ('bookmarks', 'notes', 'read_marks', 'ui_seen', 'sources', 'source_aliases', 'articles',
              'article_aliases', 'uid_aliases', 'tombstones', 'alias_tombstones', 'instance', 'flyway_schema_history')
    kinds = ('source', 'article', 'event', 'place', 'picture', 'goal', 'view', 'point', 'period')
    readable = ('source', 'article')
    shows = ('read', 'opened', 'all')
    limits = (-1, 0, 1, 3, 200, 1000, 100000)
    marked = 5
    missing_id = '00000000-0000-4000-8000-000000000000'
    seeded_words = ('equivalence', 'histmersion_equivalence_no_match', 'Ünïcode', 'note')

    def __init__(self, args):
        self.args = args
        self.root = pathlib.Path(__file__).resolve().parents[2]
        self.scratch = args.scratch.resolve()
        if self.root / 'target' not in self.scratch.parents:
            raise ValueError('scratch must be a child of this worktree target/')
        self.connection = ['-h', '127.0.0.1', '-p', '55473', '-U', 'histmersion']

    def command(self, command, timeout=600):
        print('$ ' + shlex.join(map(str, command)), flush=True)
        result = subprocess.run(list(map(str, command)), capture_output=True, text=True, timeout=timeout)
        print('exit ' + str(result.returncode), flush=True)
        if result.returncode:
            raise RuntimeError(result.stderr[-12000:] or result.stdout[-12000:])
        return result.stdout

    def sql(self, sql, database=None):
        return self.command([self.args.pg_bin / 'psql', *self.connection, '-XAt',
                             '-v', 'ON_ERROR_STOP=1', '-d', database or self.database, '-c', sql])

    def rows(self, sql):
        return json.loads(self.sql('SELECT coalesce(json_agg(r), \'[]\'::json) FROM (' + sql + ') r'))

    def counts(self):
        return {table: self.rows('SELECT count(*) AS count FROM ' + table)[0]['count'] for table in self.tables}

    def restore(self):
        if not self.args.backup or not self.args.backup.is_file():
            raise ValueError('--backup must name an existing dump')
        if shutil.disk_usage(self.root).free < self.args.minimum_free_gb * 1000000000:
            raise RuntimeError('less than the required free disk space before restore')
        exists = "SELECT datname FROM pg_database WHERE datname = '" + self.database + "'"
        if self.sql(exists, 'postgres').strip():
            raise RuntimeError('the copy already exists; refusing to replace another run')
        self.scratch.mkdir(parents=True, exist_ok=True)
        listing = self.command([self.args.pg_bin / 'pg_restore', '-l', self.args.backup])
        present = {line.split()[6] for line in listing.splitlines() if ' TABLE DATA public ' in line}
        if not set(self.tables).issubset(present):
            raise RuntimeError('backup is missing a required table: ' + ', '.join(sorted(set(self.tables) - present)))
        self.sql('CREATE DATABASE ' + self.database, 'postgres')
        try:
            restore = [self.args.pg_bin / 'pg_restore', *self.connection, '-d', self.database,
                       '--no-owner', '--exit-on-error']
            self.command([*restore, '--schema-only', self.args.backup], timeout=1800)
            self.command([*restore, '--data-only', '--disable-triggers',
                          *['--table=' + table for table in self.tables], self.args.backup], timeout=3600)
            self.sql('ANALYZE')
            counts = self.counts()
            (self.scratch / 'counts.json').write_text(json.dumps(counts, indent=2) + '\n')
            print(json.dumps(counts, sort_keys=True), flush=True)
        except BaseException:
            self.drop()
            raise

    def drop(self):
        self.sql('DROP DATABASE IF EXISTS ' + self.database + ' WITH (FORCE)', 'postgres')
        if self.scratch.exists():
            shutil.rmtree(self.scratch)
        print('copy and scratch removed', flush=True)

    def server_command(self, side):
        port = self.port(side)
        with socket.socket() as available:
            available.bind(('127.0.0.1', port))
        home = self.scratch / (side + '-home')
        (home / 'config').mkdir(parents=True, exist_ok=True)
        empty = home / 'empty.conf'
        empty.touch()
        env = dict(HOME=str(home), PATH='/usr/bin:/bin', TMPDIR=str(home),
                   HISTMERSION_CONFIG=str(empty), HISTMERSION_CONFIG_DIR=str(home / 'config'),
                   HISTMERSION_RUNTIME='false', HISTMERSION_INIT_AUTO='false',
                   HISTMERSION_DATA_DIR=str(home / 'data'), HISTMERSION_INIT_DATA_DIR=str(home / 'init-data'),
                   HISTMERSION_BACKUPS_DIR=str(home / 'backups'), HISTMERSION_LOG_DIR=str(home / 'logs'),
                   HISTMERSION_AGENTS_ENABLED='false', HISTMERSION_DB_USER='histmersion', HISTMERSION_DB_PASS='',
                   HISTMERSION_DB_URL='jdbc:postgresql://127.0.0.1:55473/' + self.database,
                   HISTMERSION_PORT=str(port), HISTMERSION_BIND='127.0.0.1',
                   HISTMERSION_DB_INSTANCE_LOCK_SERVER=str(port),
                   HISTMERSION_SPOOL_DIR=str(home / 'originals'), HISTMERSION_ACQUIRE_SPOOL_DIR=str(home / 'acquired'))
        services = ('CONVERTER_URL PUBLIC_URL SOURCE_URL UI_DOCS_URL SERVER_URL PERIODO_URL MEDIA_WIKIDATA_API '
                    'MEDIA_COMMONS_API MEDIA_OPEN_LIBRARY_URL MEDIA_MET_API MEDIA_CLEVELAND_API MEDIA_AIC_API '
                    'MEDIA_AIC_IIIF MEDIA_LOC_API MEDIA_PLEIADES_API MEDIA_OPEN_CONTEXT_API MEDIA_SMITHSONIAN_API '
                    'MEDIA_EUROPEANA_API EVENTS_GVP_URL EVENTS_NOAA_URL EVENTS_WIKIDATA_SPARQL EVENTS_WIKIDATA_API '
                    'ACQUIRE_OPENALEX_URL ACQUIRE_CROSSREF_URL ACQUIRE_UNPAYWALL_URL ACQUIRE_CORE_URL '
                    'ACQUIRE_SEMANTIC_SCHOLAR_URL ACQUIRE_EUROPEPMC_URL ACQUIRE_PMC_DATASET_URL ACQUIRE_ZENODO_URL '
                    'ACQUIRE_DATACITE_URL ACQUIRE_DOI_HANDLES_URL ACQUIRE_ARXIV_URL ACQUIRE_ARCHIVE_ORG_URL '
                    'ACQUIRE_WIKIPEDIA_URL ACQUIRE_RETRACTION_WATCH_CSV_URL ACQUIRE_ARXIV_API_URL AGENTS_ANTHROPIC_URL')
        env.update({'HISTMERSION_' + service: 'http://127.0.0.1:9' for service in services.split()})
        if side == 'master':
            return [str(self.args.master_server)], env
        if not self.args.classpath_file or not self.args.java:
            raise ValueError('next requires --java and --classpath-file from show server/Runtime/fullClasspath')
        classpath = self.classpath(self.args.classpath_file.read_text())
        return [str(self.args.java), '-Xmx2g', '-cp', classpath, 'com.histmersion.server.histmersionServer'], env

    def classpath(self, shown):
        refs = re.findall(r'Attributed\(([^)]+)\)', shown)
        paths = [pathlib.Path(ref.split('>')[0].replace('${OUT}', str(self.root / 'target/out'))
                             .replace('${CSR_CACHE}', str(self.args.coursier_cache))) for ref in refs]
        missing = [str(path) for path in paths if not path.is_file()]
        if not paths or missing:
            raise ValueError('no complete runtime classpath in --classpath-file: ' + ', '.join(missing))
        return os.pathsep.join(map(str, paths))

    def port(self, side):
        return self.args.master_port if side == 'master' else self.args.next_port

    def serve(self, side):
        command, env = self.server_command(side)
        os.execve(command[0], command, env)

    def corpus(self):
        size = str(self.marked)
        sources = [row['key'] for row in self.rows(
            'SELECT citekey AS key FROM sources ORDER BY lower(title), citekey LIMIT ' + size)]
        articles = [row['key'] for row in self.rows(
            'SELECT slug AS key FROM articles ORDER BY lower(title), slug LIMIT ' + size)]
        aliases = [row['key'] for row in self.rows('SELECT alias AS key FROM source_aliases ORDER BY alias LIMIT 1')]
        return dict(sources=sources, articles=articles, aliases=aliases)

    def seeds(self, corpus):
        writes = []
        for number, key in enumerate(corpus['sources']):
            target = dict(kind='source', id=key)
            writes.append(('POST', '/api/bookmarks', dict(target=target, label='equivalence source ' + str(number))))
            writes.append(('PUT', '/api/reading', dict(kind='source', id=key, read=number % 2 == 0)))
            writes.append(('POST', '/api/notes', dict(target=target, text='equivalence note on a source\n\n- ' +
                                                                         str(number) + ' Ünïcode — dash')))
        for number, key in enumerate(corpus['articles']):
            target = dict(kind='article', id=key)
            writes.append(('POST', '/api/bookmarks', dict(target=target)))
            writes.append(('POST', '/api/reading/opened', dict(kind='article', id=key)))
            if number % 2 == 0:
                writes.append(('PUT', '/api/reading', dict(kind='article', id=key, read=True)))
            writes.append(('POST', '/api/notes', dict(target=target, text='equivalence note on an article ' +
                                                                         str(number))))
        for alias in corpus['aliases']:
            writes.append(('PUT', '/api/reading', dict(kind='source', id=alias, read=True)))
            writes.append(('POST', '/api/bookmarks', dict(target=dict(kind='source', id=alias))))
        for kind in ('event', 'place', 'picture', 'goal'):
            target = dict(kind=kind, id='histmersion-equivalence-' + kind)
            writes.append(('POST', '/api/bookmarks', dict(target=target, title='equivalence ' + kind)))
            writes.append(('POST', '/api/notes', dict(target=target, text='equivalence note on a ' + kind,
                                                      title='equivalence ' + kind)))
        point = {'kind': 'point', 'lat': 37.97, 'lon': 23.72, 'zoom': 9.5, 'from': -500, 'to': -400}
        writes.append(('POST', '/api/bookmarks', dict(target=point, title='equivalence point')))
        south = {'kind': 'point', 'lat': -33.866, 'lon': -151.2, 'from': 1200, 'to': 1200}
        writes.append(('POST', '/api/bookmarks', dict(target=south, title='equivalence southern point')))
        writes.append(('POST', '/api/notes', dict(target=point, text='equivalence note on a point',
                                                  title='equivalence point')))
        writes.append(('POST', '/api/bookmarks', dict(target=dict(kind='view', view='#tags=x&from=-1200',
                                                                  lat=41.0, lon=29.0, zoom=4.0),
                                                      label='equivalence view', title='equivalence saved view')))
        writes.append(('POST', '/api/bookmarks', dict(target=dict(kind='view', view='#q=bronze', zoom=10.25),
                                                      title='equivalence zoomed view')))
        writes.append(('POST', '/api/bookmarks', dict(target={'kind': 'period', 'from': -1200, 'to': -1150},
                                                      title='equivalence period')))
        return writes

    def seed(self):
        corpus = self.corpus()
        accepted, refused = collections.Counter(), collections.Counter()
        for method, path, body in self.seeds(corpus):
            answer, _ = self.send('master', method, path, body)
            label = method + ' ' + path
            if 200 <= answer['status'] < 300:
                accepted[label] += 1
            else:
                refused[label + ' ' + str(answer['status'])] += 1
        summary = dict(accepted=dict(accepted), refused=dict(refused),
                       counts={table: count for table, count in self.counts().items()
                               if table in ('bookmarks', 'notes', 'read_marks')})
        print(json.dumps(summary, sort_keys=True), flush=True)
        return summary

    @staticmethod
    def kind_words(include_invalid):
        found = [{}] + [{'kind': kind} for kind in Equivalence.kinds]
        if include_invalid:
            found.append({'kind': 'nonsense', 'invalid': True})
        return found

    def cases(self, listed):
        cases = []

        def rest(group, path, query=None, invalid=False, malformed=False):
            case = dict(group=group, path=path, query=query or {})
            if invalid:
                case['invalid'] = True
            if malformed:
                case['malformed'] = True
            cases.append(case)

        def tool(group, master_name, next_name, master, current):
            cases.append(dict(group=group, tool=master_name, next_tool=next_name, master=master, next=current))

        def filtered(found):
            return {key: value for key, value in found.items() if key != 'invalid'}

        for found in self.kind_words(True):
            invalid = found.get('invalid', False)
            rest('bookmarks', '/api/bookmarks', filtered(found), invalid)
            rest('notes', '/api/notes', filtered(found), invalid)
            tool('mcp-bookmarks', 'bookmarks', 'bookmarks', filtered(found), filtered(found))
            tool('mcp-notes', 'notes', 'notes', filtered(found), filtered(found))
        for word in self.seeded_words:
            rest('bookmarks', '/api/bookmarks', {'q': word})
            rest('notes', '/api/notes', {'q': word})
            tool('mcp-bookmarks', 'bookmarks', 'bookmarks', {'query': word}, {'q': word})
            tool('mcp-notes', 'notes', 'notes', {'query': word}, {'q': word})
        for limit in self.limits:
            rest('bookmarks', '/api/bookmarks', {'limit': limit})
            rest('notes', '/api/notes', {'limit': limit})
            rest('reading', '/api/reading', {'limit': limit, 'show': 'all'})
            tool('mcp-bookmarks', 'bookmarks', 'bookmarks', {'limit': limit}, {'limit': limit})
            tool('mcp-notes', 'notes', 'notes', {'limit': limit}, {'limit': limit})
        for item in listed['items']:
            rest('notes', '/api/notes', {'kind': item['kind'], 'id': item['id']})
            tool('mcp-notes', 'notes', 'notes', {'kind': item['kind'], 'item': item['id']},
                 {'kind': item['kind'], 'id': item['id']})
        for note in listed['notes']:
            rest('note', '/api/notes/' + note)
            tool('mcp-note', 'notes', 'note', {'id': note}, {'id': note})
        rest('note', '/api/notes/' + self.missing_id)
        rest('note', '/api/notes/not-a-uuid', malformed=True)
        tool('mcp-note', 'notes', 'note', {'id': self.missing_id}, {'id': self.missing_id})
        for found in self.kind_words(True):
            for show in (None, *self.shows):
                query = filtered(found) | ({'show': show} if show else {})
                rest('reading', '/api/reading', query, found.get('invalid', False))
        rest('reading', '/api/reading', {'show': 'nonsense'}, invalid=True)
        for kind in (None, *self.kinds, 'nonsense'):
            base = {'kind': kind} if kind else {}
            invalid = kind == 'nonsense'
            rest('unread', '/api/reading/unread', base, invalid)
            for limit in self.limits:
                rest('unread', '/api/reading/unread', base | {'limit': limit}, invalid)
        for kind in (None, *self.readable):
            base = {'kind': kind} if kind else {}
            total = listed['unread'].get(kind or 'source', 0)
            for offset in sorted({-5, 0, 1, 50, max(total - 1, 0), total, total + 1, 100000}):
                rest('unread', '/api/reading/unread', base | {'offset': offset})
                rest('unread', '/api/reading/unread', base | {'offset': offset, 'limit': 3})
            for offset in range(0, max(total, 1), self.args.page):
                rest('unread-pages', '/api/reading/unread', base | {'limit': self.args.page, 'offset': offset})
        return list({json.dumps(case, sort_keys=True): case for case in cases}.values())

    def listed(self):
        bookmarks, _ = self.send('master', 'GET', '/api/bookmarks?limit=1000')
        notes, _ = self.send('master', 'GET', '/api/notes?limit=1000')
        items = []
        for entry in (bookmarks['body'] if isinstance(bookmarks['body'], list) else []) + \
                     (notes['body'] if isinstance(notes['body'], list) else []):
            target = entry.get('target', {})
            if target.get('id') and {'kind': target['kind'], 'id': target['id']} not in items:
                items.append({'kind': target['kind'], 'id': target['id']})
        unread = {}
        for kind in self.readable:
            page, _ = self.send('master', 'GET', '/api/reading/unread?limit=1&kind=' + kind)
            unread[kind] = page['body'].get('total', 0) if isinstance(page['body'], dict) else 0
        identified = [entry['id'] for entry in (notes['body'] if isinstance(notes['body'], list) else [])]
        return dict(items=items, notes=identified, unread=unread)

    def send(self, side, method, path, body=None):
        url = 'http://127.0.0.1:' + str(self.port(side)) + path
        data = json.dumps(body).encode() if body is not None else None
        headers = {'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream'}
        token = os.environ.get('HISTMERSION_' + side.upper() + '_TOKEN')
        if token:
            headers['Authorization'] = 'Bearer ' + token
        started = time.monotonic()
        try:
            request = urllib.request.Request(url, data=data, headers=headers, method=method)
            with urllib.request.urlopen(request, timeout=self.args.timeout) as response:
                status, text = response.status, response.read().decode()
        except urllib.error.HTTPError as error:
            status, text = error.code, error.read().decode()
        elapsed = time.monotonic() - started
        if text.startswith('event:') or text.startswith('data:'):
            text = next(line[5:].strip() for line in text.splitlines() if line.startswith('data:'))
        try:
            value = json.loads(text)
        except ValueError:
            value = text
        return dict(status=status, body=value), elapsed

    def read(self, side, case):
        if 'tool' in case:
            name = case['next_tool'] if side == 'next' else case['tool']
            return self.send(side, 'POST', '/mcp', dict(jsonrpc='2.0', id=1, method='tools/call',
                                                        params=dict(name=name, arguments=case[side])))
        query = urllib.parse.urlencode(case['query'], doseq=True)
        return self.send(side, 'GET', case['path'] + ('?' + query if query else ''))

    @staticmethod
    def result(answer):
        body = answer['body']
        if not isinstance(body, dict) or not isinstance(body.get('result'), dict):
            return None
        result = body['result']
        content = result.get('content') or [{}]
        return result.get('isError') is True, content[0].get('text')

    @staticmethod
    def refusal(answer):
        return isinstance(answer['body'], dict) and 'problems' in answer['body']

    def comparable(self, before, after, case):
        if 'tool' in case:
            master, current = self.result(before), self.result(after)
            if master is None or current is None:
                return before, after, None
            if isinstance(master[1], str) and master[1].startswith('_') and current[0]:
                return master, master, 'migration §6: an MCP refusal in next\'s problem sentences'
            return master, current, None
        if before['status'] == after['status'] >= 400 and self.refusal(before) and self.refusal(after) and \
                'outcome' in after['body']:
            return before, before, 'migration §6: the wire Error {outcome, problems}'
        if case.get('malformed') and before['status'] == 404 and after['status'] == 400 and \
                self.refusal(after) and after['body'].get('outcome') == 'Usage':
            return after, after, 'migration §6: personal ids are UUIDs, a malformed one answered as Usage'
        if case.get('invalid') and before['status'] in (200, 400) and after['status'] == 400 and \
                self.refusal(after) and after['body'].get('outcome') == 'Usage':
            return after, after, 'migration §6: a filter word outside the Kind or Show enum answers Usage'
        return before, after, None

    @staticmethod
    def same(left, right):
        if isinstance(left, bool) or isinstance(right, bool):
            return type(left) is type(right) and left == right
        if isinstance(left, dict) and isinstance(right, dict):
            return left.keys() == right.keys() and all(Equivalence.same(left[key], right[key]) for key in left)
        if isinstance(left, (list, tuple)) and isinstance(right, (list, tuple)):
            return len(left) == len(right) and all(Equivalence.same(a, b) for a, b in zip(left, right))
        return left == right

    def compare(self, label):
        self.scratch.mkdir(parents=True, exist_ok=True)
        folder = self.scratch / label
        if folder.exists():
            shutil.rmtree(folder)
        folder.mkdir()
        listed = self.listed()
        cases = self.cases(listed)
        if self.args.groups:
            cases = [case for case in cases if case['group'] in self.args.groups]
        (folder / 'cases.json').write_text(json.dumps(cases, indent=2, ensure_ascii=False) + '\n')
        totals, differences, intended = collections.Counter(), collections.Counter(), collections.Counter()
        latencies = collections.defaultdict(list)
        with (folder / 'answers.jsonl').open('w') as answers:
            for number, case in enumerate(cases):
                before, master_time = self.read('master', case)
                after, next_time = self.read('next', case)
                left, right, reason = self.comparable(before, after, case)
                totals[case['group']] += 1
                latencies[case['group']].append([master_time, next_time])
                answers.write(json.dumps(dict(case=case, master=before, next=after), ensure_ascii=False) + '\n')
                if reason:
                    intended[reason] += 1
                if not self.same(left, right) or before['status'] >= 500 or after['status'] >= 500:
                    differences[case['group']] += 1
                    texts = [json.dumps(value, indent=2, sort_keys=True, ensure_ascii=False) + '\n'
                             for value in (left, right)]
                    (folder / (str(number) + '.diff')).write_text(
                        json.dumps(case, ensure_ascii=False) + '\n' +
                        ''.join(difflib.unified_diff(texts[0].splitlines(True), texts[1].splitlines(True),
                                                     fromfile='master', tofile='next')))
                    print('DIFFERENT ' + label + ' ' + str(number) + ' ' + case['group'], flush=True)
        summary = dict(pass_=label, unread=listed['unread'], items=len(listed['items']), notes=len(listed['notes']),
                       counts=dict(totals), differences=dict(differences), intended=dict(intended))
        summary['latency_seconds'] = {
            group: {side: {name: sorted(pair[index] for pair in times)[min(len(times) - 1, int(len(times) * quantile))]
                           for name, quantile in (('p50', .5), ('p95', .95))}
                    for index, side in enumerate(('master', 'next'))}
            for group, times in latencies.items()}
        (folder / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
        print(json.dumps(summary, sort_keys=True), flush=True)
        return 1 if differences else 0

    def ready(self, side, process):
        deadline = time.monotonic() + self.args.startup_timeout
        while True:
            if process.poll() is not None:
                raise RuntimeError(side + ' exited during startup; inspect its scratch log')
            try:
                answer, _ = self.send(side, 'GET', '/api/reading/unread?limit=1')
                if answer['status'] != 200:
                    raise RuntimeError(side + ' readiness returned ' + str(answer['status']))
                return
            except urllib.error.URLError:
                if time.monotonic() >= deadline:
                    raise TimeoutError(side + ' startup deadline exceeded')
                time.sleep(.25)

    def run(self):
        self.restore()
        processes = []
        try:
            with contextlib.ExitStack() as stack:
                for side in ('master', 'next'):
                    command, env = self.server_command(side)
                    log = stack.enter_context((self.scratch / (side + '.log')).open('w'))
                    processes.append(subprocess.Popen(command, env=env, stdout=log, stderr=subprocess.STDOUT))
                    self.ready(side, processes[-1])
                restored = self.compare('restored')
                self.seed()
                seeded = self.compare('seeded')
                return restored or seeded
        except BaseException:
            for side in ('master', 'next'):
                path = self.scratch / (side + '.log')
                if path.exists():
                    print(side + ' server log tail:\n' + path.read_text()[-4000:], flush=True)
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
            if not self.args.keep:
                self.drop()


def main():
    root = pathlib.Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(
        description='M2 personal read comparison on one restored test-only copy. Raw answers stay under target/ '
                    'and drop removes them.')
    parser.add_argument('command', choices=('restore', 'master', 'next', 'compare', 'seed', 'drop', 'run'))
    parser.add_argument('--backup', type=pathlib.Path)
    parser.add_argument('--pg-bin', type=pathlib.Path, default=root / 'runtime/postgres/.pixi/envs/default/bin')
    parser.add_argument('--master-server', type=pathlib.Path,
                        default=pathlib.Path.home() / 'Applications/Histmersion/bin/histmersion-server')
    parser.add_argument('--java', type=pathlib.Path)
    parser.add_argument('--classpath-file', type=pathlib.Path,
                        help='the output of sbt "show server/Runtime/fullClasspath"')
    parser.add_argument('--coursier-cache', type=pathlib.Path,
                        default=pathlib.Path.home() / 'Library/Caches/Coursier/v1')
    parser.add_argument('--scratch', type=pathlib.Path, default=root / 'target/personal-read-equivalence')
    parser.add_argument('--label', default='restored', choices=('restored', 'seeded'))
    parser.add_argument('--master-port', type=int, default=18482)
    parser.add_argument('--next-port', type=int, default=18483)
    parser.add_argument('--minimum-free-gb', type=int, default=15)
    parser.add_argument('--page', type=int, default=200)
    parser.add_argument('--timeout', type=int, default=120)
    parser.add_argument('--startup-timeout', type=int, default=240)
    parser.add_argument('--keep', action='store_true', help='run: leave the copy and scratch for inspection')
    parser.add_argument('--groups', nargs='+',
                        choices=('bookmarks', 'notes', 'note', 'reading', 'unread', 'unread-pages',
                                 'mcp-bookmarks', 'mcp-notes', 'mcp-note'))
    args = parser.parse_args()
    if args.master_port == args.next_port or not all(1024 <= port <= 65535 and port not in (5432, 55473, 55573)
                                                     for port in (args.master_port, args.next_port)):
        parser.error('use two distinct unprivileged HTTP ports, separate from database ports')
    if args.minimum_free_gb < 15 or min(args.page, args.timeout, args.startup_timeout) <= 0:
        parser.error('at least 15 GB free and positive page/time limits are required')
    runner = Equivalence(args)
    if args.command in ('master', 'next'):
        runner.serve(args.command)
    elif args.command == 'compare':
        return runner.compare(args.label)
    elif args.command == 'seed':
        runner.seed()
    elif args.command == 'run':
        return runner.run()
    elif args.command == 'restore':
        runner.restore()
    else:
        runner.drop()
    return 0


def interrupted(signum, frame):
    raise SystemExit(128 + signum)


if __name__ == '__main__':
    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGHUP, interrupted)
    sys.exit(main())
