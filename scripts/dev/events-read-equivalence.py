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
    database = 'histmersion_l3s8_test'
    tables = ('places', 'sources', 'findings', 'finding_places', 'source_chunks',
              'attestations', 'corrections', 'instance', 'flyway_schema_history')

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

    def restore(self):
        if not self.args.backup or not self.args.backup.is_file():
            raise ValueError('--backup must name an existing dump')
        if shutil.disk_usage(self.root).free < self.args.minimum_free_gb * 1000000000:
            raise RuntimeError('less than the required free disk space before restore')
        if self.sql("SELECT datname FROM pg_database WHERE datname = 'histmersion_l3s8_test'", 'postgres').strip():
            raise RuntimeError('the copy already exists; refusing to replace another run')
        self.scratch.mkdir(parents=True, exist_ok=True)
        listing = self.command([self.args.pg_bin / 'pg_restore', '-l', self.args.backup])
        tables = sorted({line.split()[6] for line in listing.splitlines()
                         if ' TABLE DATA public ' in line and
                         (line.split()[6].startswith('event') or line.split()[6] in self.tables)})
        if not set(self.tables).issubset(tables) or 'events' not in tables:
            raise RuntimeError('backup is missing a required table')
        self.sql('CREATE DATABASE histmersion_l3s8_test', 'postgres')
        try:
            restore = [self.args.pg_bin / 'pg_restore', *self.connection, '-d', self.database,
                       '--no-owner', '--no-acl', '--exit-on-error']
            self.command([*restore, '--schema-only', self.args.backup], timeout=1800)
            self.command([*restore, '--data-only', '--disable-triggers',
                          *['--table=' + table for table in tables], self.args.backup], timeout=3600)
            self.sql('ANALYZE')
            counts = {table: self.rows('SELECT count(*) AS count FROM ' + table)[0]['count'] for table in tables}
            (self.scratch / 'counts.json').write_text(json.dumps(counts, indent=2) + '\n')
            print(json.dumps(counts, sort_keys=True), flush=True)
        except BaseException:
            self.drop()
            raise

    def drop(self):
        self.sql('DROP DATABASE IF EXISTS histmersion_l3s8_test WITH (FORCE)', 'postgres')
        if self.scratch.exists():
            shutil.rmtree(self.scratch)
        print('copy and scratch removed', flush=True)

    def server_command(self, side):
        port = self.args.master_port if side == 'master' else self.args.next_port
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
            raise ValueError('next requires --java and --classpath-file from export server/Runtime/fullClasspath')
        return [str(self.args.java), '-Xmx2g', '-cp', self.runtime_classpath(self.args.classpath_file),
                'com.histmersion.server.histmersionServer'], env

    def runtime_classpath(self, path):
        lines = path.read_text().splitlines()
        classpath = next((line for line in reversed(lines) if line.startswith('/') and '.jar' in line), None)
        if classpath is None:
            refs = re.findall(r'Attributed\(([^)]+)\)', '\n'.join(lines))
            if not refs:
                exported = next((line for line in reversed(lines) if line.startswith('List(') and line.endswith(')')), None)
                refs = exported[5:-1].split(', ') if exported else []
            paths = [pathlib.Path(ref.split('>')[0].replace('${OUT}', str(self.root / 'target/out'))
                                 .replace('${CSR_CACHE}', str(self.args.coursier_cache))) for ref in refs]
            if not paths or any(not path.exists() for path in paths):
                raise ValueError('no complete runtime classpath in --classpath-file: ' +
                                 ', '.join(str(path) for path in paths if not path.exists()))
            classpath = os.pathsep.join(map(str, paths))
        return classpath

    def serve(self, side):
        command, env = self.server_command(side)
        os.execve(command[0], command, env)

    def samples(self):
        events = self.rows('''SELECT id, label, kind, historicity, place_id, citekey,
            not_before, begin_by, end_from, not_after, uncertainty, central,
            CASE WHEN citekey IS NOT NULL OR EXISTS (SELECT 1 FROM attestations a
                 WHERE a.target_type = 'event' AND a.target_id = e.id) THEN 'attested' ELSE 'catalogue' END AS tier
            FROM events e ORDER BY id''')
        if not events:
            raise RuntimeError('the restored corpus has no events')
        tags = self.rows('SELECT DISTINCT unnest(tags) AS tag FROM sources ORDER BY tag')
        places = self.rows('''SELECT e.place_id AS id, p.label, count(*) AS count,
            ST_X(ST_PointOnSurface(p.geom)) AS lon, ST_Y(ST_PointOnSurface(p.geom)) AS lat
            FROM events e JOIN places p ON p.id = e.place_id GROUP BY e.place_id, p.id
            ORDER BY count(*) DESC, e.place_id LIMIT 5''')
        periods = self.rows('''SELECT floor(coalesce(not_before, begin_by)::numeric / 100)::int * 100 AS start,
            count(*) AS count FROM events WHERE coalesce(not_before, begin_by) IS NOT NULL
            GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 5''')
        corrections = self.rows("SELECT DISTINCT target_id AS id FROM corrections WHERE target_kind = 'event' ORDER BY target_id")
        selected = {}
        categories = collections.Counter()
        for event in events:
            category = ('undated' if event['uncertainty'] is None
                        else 'imprecise' if event['uncertainty'] > 500 else 'dated')
            categories[category] += 1
            if categories[category] <= self.args.sample_size:
                selected[event['id']] = event
        for field in ('kind', 'historicity', 'tier'):
            for value in sorted({event[field] for event in events}):
                event = next(event for event in events if event[field] == value)
                selected[event['id']] = event
        for correction in corrections:
            event = next((event for event in events if event['id'] == correction['id']), None)
            if event:
                selected[event['id']] = event
        for event in [event for event in events if event.get('central') == 0][:self.args.sample_size]:
            selected[event['id']] = event
        for event in [event for event in events if event['not_before'] is None or event['not_after'] is None][:self.args.sample_size]:
            selected[event['id']] = event
        cases = []

        def rest(group, path, query=None):
            cases.append(dict(group=group, path=path, query=query or {}))

        queries = [{}]
        for field in ('kind', 'historicity', 'tier'):
            queries.extend({field: value} for value in sorted({event[field] for event in events}))
        queries.extend({'kind': value} for value in ('natural', 'human', '!natural', '!human', 'missing_kind'))
        for row in tags:
            queries.append({'tag': [row['tag']]})
        for place in places:
            queries.extend([{'placeId': place['id']}, {'place': [place['id']]}, {'place': [place['label']]}])
            if place['lon'] is not None:
                lon, lat = place['lon'], place['lat']
                queries.extend([{'area': f'{lon - 1},{lat - 1},{lon + 1},{lat + 1}'},
                                {'area': f'{lon},{lat},{lon},{lat}'}])
        for period in periods:
            start = period['start'] or 1
            end = start + 99
            queries.extend([{'from': start, 'to': end}, {'from': end, 'to': start},
                            {'from': start}, {'to': end}, {'from': start, 'to': start}])
        queries.extend([{'from': '' , 'to': ''}, {'from': 2099, 'to': 2100},
                        {'text': 'histmersion_equivalence_no_match'}, {'text': '%'}, {'text': '_'},
                        {'placeId': 'missing_equivalence_place'}, {'area': '0,0,0,0'},
                        {'context': True}, {'context': False}, {'limit': 1}, {'limit': 3, 'offset': 1},
                        {'limit': 0, 'offset': -1}, {'limit': 3, 'offset': len(events) + 1}])
        for event in list(selected.values())[:self.args.sample_size]:
            word = next((word for word in event['label'].split() if len(word) >= 3), event['label'])
            queries.extend([{'text': word}, {'title': word}, {'q': word}, {'q': word, 'context': True}])
        if len(tags) > 1:
            queries.append({'tag': [tags[0]['tag'], tags[-1]['tag']]})
        if len(places) > 1:
            queries.append({'place': [places[0]['id'], places[-1]['id']]})
        if tags:
            queries.extend([{'tag': [tags[0]['tag']], 'context': True},
                            {'tag': [tags[0]['tag']], 'tier': 'catalogue', 'context': True},
                            {'tag': [tags[0]['tag']], 'tier': 'attested', 'context': False}])
        for query in queries:
            rest('list', '/api/events', query)
            rest('geo', '/api/events/geo', query)
        for event in selected.values():
            rest('detail', '/api/events/' + urllib.parse.quote(event['id'], safe=''))
            cases.append(dict(group='mcp-detail', tool='events', next_tool='event',
                              master={'id': event['id']}, next={'id': event['id']}))
        rest('missing', '/api/events/histmersion_equivalence_missing')
        rest('catalogues', '/api/events/catalogues')
        for status in (None, 'active', 'agreed', 'conflict', 'open'):
            query = {} if status is None else {'status': status}
            for page in ({}, {'limit': 1, 'offset': 0}, {'limit': 3, 'offset': 1}, {'limit': 1, 'offset': 999999}):
                rest('corrections', '/api/events/corrections', {**query, **page})
        for correction in corrections[:self.args.sample_size]:
            rest('corrections', '/api/events/corrections', {'event': correction['id']})
        for query in [{}] + [query for query in queries if 'from' in query or 'to' in query]:
            rest('leads', '/api/events/leads', query)
        for query in queries:
            common = {key: value for key, value in query.items()
                      if key in ('text', 'kind', 'historicity', 'placeId', 'from', 'to', 'limit', 'offset', 'title')}
            if common != query or '' in common.values():
                continue
            master = {('query' if key == 'text' else key): value for key, value in common.items()}
            cases.append(dict(group='mcp-events', tool='events', master=master, next=common))
        for status in (None, 'active', 'agreed', 'conflict', 'open'):
            query = {} if status is None else {'status': status}
            cases.append(dict(group='mcp-corrections', tool='event_corrections', master=query, next=query))
        for correction in corrections[:self.args.sample_size]:
            cases.append(dict(group='mcp-corrections', tool='event_corrections',
                              master={'id': correction['id']}, next={'event': correction['id']}))
        unique = list({json.dumps(case, sort_keys=True): case for case in cases}.values())
        (self.scratch / 'cases.json').write_text(json.dumps(unique, indent=2, ensure_ascii=False) + '\n')
        return unique, dict(events=len(events), tags=len(tags), places=len(places), periods=len(periods),
                            corrections=len(corrections), details=len(selected), categories=dict(categories))

    def read(self, side, case):
        port = self.args.master_port if side == 'master' else self.args.next_port
        base = 'http://127.0.0.1:' + str(port)
        if 'tool' in case:
            url = base + '/mcp'
            body = json.dumps(dict(jsonrpc='2.0', id=1, method='tools/call',
                                   params=dict(name=case.get('next_tool', case['tool']) if side == 'next' else case['tool'],
                                               arguments=case[side]))).encode()
        else:
            query = urllib.parse.urlencode({key: str(value).lower() if isinstance(value, bool) else value
                                            for key, value in case['query'].items()}, doseq=True)
            url, body = base + case['path'] + ('?' + query if query else ''), None
        headers = {'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream'}
        token = os.environ.get('HISTMERSION_' + side.upper() + '_TOKEN')
        if token:
            headers['Authorization'] = 'Bearer ' + token
        started = time.monotonic()
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data=body, headers=headers), timeout=self.args.timeout) as response:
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

    def comparable(self, before, after, case):
        if not isinstance(before['body'], dict) or not isinstance(after['body'], dict):
            return before, after, None

        def classified(answer, group, name):
            body = answer['body']
            problems = body.get('problems', []) if isinstance(body, dict) else []
            if isinstance(body, dict) and 'outcome' in body:
                if (set(body) != {'outcome', 'problems'} or len(problems) != 1 or
                        set(problems[0]) != {'group', 'case', 'text'} or
                        not isinstance(problems[0]['text'], str)):
                    return False
            return len(problems) == 1 and problems[0].get('group') == group and problems[0].get('case') == name

        if (case['group'] == 'missing' and before['status'] == after['status'] == 404 and
                classified(before, 'NotFound', 'Entity') and classified(after, 'event', 'Missing') and
                after['body'].get('outcome') == 'NotFound'):
            return before, before, 'migration §6: event Missing / new Error'
        if case.get('query', case.get('master', {})).get('status') == 'open':
            if (case['group'] == 'corrections' and before['status'] == after['status'] == 400 and
                    classified(before, 'Invalid', 'Unknown') and classified(after, 'event', 'UnknownStatus') and
                    after['body'].get('outcome') == 'Usage'):
                return before, before, 'migration §6: UnknownStatus / new Error'
            if case['group'] == 'mcp-corrections':
                left = json.loads(json.dumps(before))
                master = left.get('body', {}).get('result', {})
                current = after.get('body', {}).get('result', {})
                text = "unknown status value 'open' (one of: active, agreed, conflict)"
                if (isinstance(master, dict) and isinstance(current, dict) and
                        master.get('isError') is True and current.get('isError') is True and
                        master.get('content') == [dict(type='text', text='_' + text + '_')] and
                        current.get('content') == [dict(type='text', text=text)] and
                        classified(dict(body=master.get('structuredContent')), 'Invalid', 'Unknown')):
                    master.pop('structuredContent')
                    master['content'][0]['text'] = text
                    return left, after, 'migration §6: MCP problem projection / UnknownStatus'
        if (case.get('query') == {'from': '', 'to': ''} and before['status'] == after['status'] == 400 and
                classified(before, 'Invalid', 'Unreadable') and classified(after, 'request', 'Unreadable') and
                after['body'].get('outcome') == 'Usage' and
                before['body']['problems'][0].get('text') == after['body']['problems'][0].get('text')):
            return before, before, 'migration §6: request problem / new Error'
        return before, after, None

    @staticmethod
    def same(left, right):
        if isinstance(left, bool) or isinstance(right, bool):
            return type(left) is type(right) and left == right
        if isinstance(left, dict) and isinstance(right, dict):
            return left.keys() == right.keys() and all(Equivalence.same(left[key], right[key]) for key in left)
        if isinstance(left, list) and isinstance(right, list):
            return len(left) == len(right) and all(Equivalence.same(a, b) for a, b in zip(left, right))
        return left == right

    def compare(self):
        self.scratch.mkdir(parents=True, exist_ok=True)
        for difference in self.scratch.glob('[0-9]*.diff'):
            difference.unlink()
        cases, corpus = self.samples()
        if self.args.groups:
            cases = [case for case in cases if case['group'] in self.args.groups]
        totals = collections.Counter()
        differences = collections.Counter()
        intended = collections.Counter()
        latencies = collections.defaultdict(list)
        with (self.scratch / 'answers.jsonl').open('w') as answers:
            for number, case in enumerate(cases):
                before, master_time = self.read('master', case)
                after, next_time = self.read('next', case)
                left, right, reason = self.comparable(before, after, case)
                totals[case['group']] += 1
                latencies[case['group']].append([master_time, next_time])
                answers.write(json.dumps(dict(case=case, master=before, next=after), ensure_ascii=False) + '\n')
                answers.flush()
                if reason:
                    intended[reason] += 1
                if not self.same(left, right) or before['status'] >= 500 or after['status'] >= 500:
                    differences[case['group']] += 1
                    texts = [json.dumps(value, indent=2, sort_keys=True, ensure_ascii=False) + '\n' for value in (left, right)]
                    (self.scratch / (str(number) + '.diff')).write_text(json.dumps(case, ensure_ascii=False) + '\n' +
                        ''.join(difflib.unified_diff(texts[0].splitlines(True), texts[1].splitlines(True), fromfile='master', tofile='next')))
                    print('DIFFERENT ' + str(number) + ' ' + case['group'], flush=True)
                elif number % 25 == 0:
                    print('compared ' + str(number + 1) + '/' + str(len(cases)), flush=True)
        summary = dict(corpus=corpus, counts=dict(totals), differences=dict(differences), intended=dict(intended))
        summary['latency_seconds'] = {group: {side: {label: sorted(pair[index] for pair in times)[min(len(times) - 1, int(len(times) * quantile))]
                                                   for label, quantile in (('p50', .5), ('p95', .95))}
                                             for index, side in enumerate(('master', 'next'))}
                                      for group, times in latencies.items()}
        (self.scratch / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
        print(json.dumps(summary, sort_keys=True), flush=True)
        return 1 if differences else 0

    def run(self):
        self.runtime_classpath(self.args.classpath_file)
        order_classpath = getattr(self.args, 'order_classpath_file', None)
        if order_classpath is not None:
            self.runtime_classpath(order_classpath)
        self.restore()
        processes = []
        try:
            with contextlib.ExitStack() as stack:
                for side in ('master', 'next'):
                    command, env = self.server_command(side)
                    log = stack.enter_context((self.scratch / (side + '.log')).open('w'))
                    processes.append(subprocess.Popen(command, env=env, stdout=log, stderr=subprocess.STDOUT))
                deadline = time.monotonic() + self.args.startup_timeout
                while True:
                    if any(process.poll() is not None for process in processes):
                        raise RuntimeError('a server exited during startup; inspect its scratch log')
                    try:
                        for side in ('master', 'next'):
                            answer, _ = self.read(side, dict(path='/api/events/catalogues', query={}))
                            if answer['status'] != 200:
                                raise RuntimeError(side + ' readiness returned ' + str(answer['status']))
                        break
                    except urllib.error.URLError:
                        if time.monotonic() >= deadline:
                            raise TimeoutError('server startup deadline exceeded')
                        time.sleep(.25)
                return self.compare()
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
            self.drop()


def main():
    root = pathlib.Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description='S8 event read comparison on one restored test-only corpus. Raw answers stay under target/ and drop removes them.')
    parser.add_argument('command', choices=('restore', 'master', 'next', 'compare', 'drop', 'run'))
    parser.add_argument('--backup', type=pathlib.Path)
    parser.add_argument('--pg-bin', type=pathlib.Path, default=root / 'runtime/postgres/.pixi/envs/default/bin')
    parser.add_argument('--master-server', type=pathlib.Path, default=pathlib.Path.home() / 'Applications/Histmersion/bin/histmersion-server')
    parser.add_argument('--java', type=pathlib.Path)
    parser.add_argument('--classpath-file', type=pathlib.Path)
    parser.add_argument('--coursier-cache', type=pathlib.Path,
                        default=pathlib.Path.home() / 'Library/Caches/Coursier/v1')
    parser.add_argument('--scratch', type=pathlib.Path, default=root / 'target/events-read-equivalence')
    parser.add_argument('--master-port', type=int, default=18478)
    parser.add_argument('--next-port', type=int, default=18479)
    parser.add_argument('--minimum-free-gb', type=int, default=9)
    parser.add_argument('--sample-size', type=int, default=10)
    parser.add_argument('--timeout', type=int, default=120)
    parser.add_argument('--startup-timeout', type=int, default=180)
    parser.add_argument('--groups', nargs='+', choices=('list', 'geo', 'detail', 'missing', 'catalogues',
                                                      'corrections', 'leads', 'mcp-events', 'mcp-detail', 'mcp-corrections'))
    args = parser.parse_args()
    if args.master_port == args.next_port or not all(1024 <= port <= 65535 and port not in (5432, 55473, 55573)
                                                     for port in (args.master_port, args.next_port)):
        parser.error('use two distinct unprivileged HTTP ports, separate from database ports')
    if args.minimum_free_gb < 9 or min(args.sample_size, args.timeout, args.startup_timeout) <= 0:
        parser.error('at least 9 GB free and positive sample/time limits are required')
    runner = Equivalence(args)
    if args.command in ('master', 'next'):
        runner.serve(args.command)
    elif args.command == 'compare':
        return runner.compare()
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
