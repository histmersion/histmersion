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
    database = 'histmersion_m3search_test'
    tables = ('sources', 'source_aliases', 'source_chunks', 'findings', 'finding_places', 'edges',
              'unresolved_edges', 'instance', 'flyway_schema_history')
    unlisted = ('log_counts', 'log_events', 'log_writes', 'bookmarks', 'notes', 'read_marks')
    renamed = {'query': 'q', 'tags': 'tag', 'authors': 'author', 'places': 'place', 'topics': 'topic',
               'periodStart': 'from', 'periodEnd': 'to', 'groupBy': 'by'}
    invalid = ({'status': 'histmersion_nonsense'}, {'sort': 'nonsense'}, {'from': 'x'}, {'yearFrom': 'x'},
               {'minLon': 0, 'minLat': 91, 'maxLon': 1, 'maxLat': 92})
    words = ('bronze', '"sea peoples"', 'tin -copper', 'tin or copper', 'the', 'migration', 'ancient dna',
             'pottery kiln', 'collapse', 'horse', 'histmersion_equivalence_no_match')
    statements = ('SELECT citekey, year, status FROM sources ORDER BY citekey',
                  'SELECT count(*) AS n, status FROM sources GROUP BY status ORDER BY status',
                  'SELECT id, claim FROM findings ORDER BY id LIMIT 3',
                  'SELECT count(*) AS n FROM findings',
                  'SELECT citekey, period FROM sources ORDER BY citekey LIMIT 50',
                  'SELECT tag, count(*) AS n FROM sources, unnest(tags) AS tag GROUP BY tag ORDER BY n DESC, tag LIMIT 20',
                  'SELECT 1; SELECT 2', 'DELETE FROM sources', 'SET TRANSACTION READ WRITE',
                  'WITH x AS (DELETE FROM sources RETURNING 1) SELECT * FROM x',
                  "SELECT pg_read_file('/etc/hosts')", 'SELECT nonsense FROM nowhere', '',
                  'SELECT * FROM log_writes LIMIT 1', 'SELECT * FROM read_marks LIMIT 1')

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
        exists = "SELECT datname FROM pg_database WHERE datname = '" + self.database + "'"
        if self.sql(exists, 'postgres').strip():
            raise RuntimeError('the copy already exists; refusing to replace another run')
        self.scratch.mkdir(parents=True, exist_ok=True)
        listing = self.command([self.args.pg_bin / 'pg_restore', '-l', self.args.backup])
        tables = sorted({line.split()[6] for line in listing.splitlines()
                         if ' TABLE DATA public ' in line and
                         (line.split()[6].startswith('place') or line.split()[6] in self.tables)})
        if not set(self.tables).issubset(tables) or 'places' not in tables:
            raise RuntimeError('backup is missing a required table')
        self.sql('CREATE DATABASE ' + self.database, 'postgres')
        try:
            restore = [self.args.pg_bin / 'pg_restore', *self.connection, '-d', self.database,
                       '--no-owner', '--exit-on-error']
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
        self.sql('DROP DATABASE IF EXISTS ' + self.database + ' WITH (FORCE)', 'postgres')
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

    def serve(self, side):
        command, env = self.server_command(side)
        os.execve(command[0], command, env)

    @staticmethod
    def filters(corpus):
        found = [{}]
        found.extend({'q': word} for word in Equivalence.words)
        found.extend({'tag': [tag]} for tag in corpus['tags'])
        if len(corpus['tags']) > 1:
            found.append({'tag': corpus['tags'][:2]})
        found.append({'tag': ['histmersion_equivalence_no_tag']})
        for author in corpus['authors']:
            found.extend([{'author': [author]}, {'author': [author.split(',')[0].lower()]}])
        for place in corpus['places']:
            found.extend([{'place': [place['id']]}, {'place': [place['label']]}])
            if place['lon'] is not None:
                lon, lat = place['lon'], place['lat']
                found.append({'minLon': lon - 1, 'minLat': lat - 1, 'maxLon': lon + 1, 'maxLat': lat + 1})
        if len(corpus['places']) > 1:
            found.append({'place': [corpus['places'][0]['id'], corpus['places'][-1]['id']]})
        found.extend({'place': [region]} for region in corpus['regions'])
        found.extend({'topic': [topic]} for topic in corpus['topics'])
        found.extend({'status': [status]} for status in corpus['statuses'])
        if len(corpus['statuses']) > 1:
            found.append({'status': corpus['statuses'][:2]})
        found.extend([{'yearFrom': 2020}, {'yearFrom': 1980, 'yearTo': 2005}, {'yearTo': 1950}])
        for start in corpus['periods']:
            found.extend([{'from': start, 'to': start + 99}, {'from': start}, {'to': start + 99}])
        found.extend([{'minLon': 170, 'minLat': -25, 'maxLon': -170, 'maxLat': -10},
                      {'minLon': -180, 'minLat': -90, 'maxLon': 180, 'maxLat': 90}])
        found.extend({'title': word} for word in corpus['titles'])
        if corpus['tags'] and corpus['places'] and corpus['periods']:
            found.append({'q': 'bronze', 'tag': corpus['tags'][:1], 'from': corpus['periods'][0],
                          'to': corpus['periods'][0] + 500, 'place': [corpus['places'][0]['id']]})
        return found

    def corpus(self):
        size = str(self.args.sample_size)
        tags = [row['tag'] for row in self.rows(
            'SELECT tag, count(*) AS n FROM sources, unnest(tags) AS tag GROUP BY tag ORDER BY n DESC, tag LIMIT ' + size)]
        authors = [row['author'] for row in self.rows(
            'SELECT author, count(*) AS n FROM sources, unnest(authors) AS author GROUP BY author '
            'ORDER BY n DESC, author LIMIT ' + size)]
        topics = [row['topic'] for row in self.rows(
            'SELECT topic, count(*) AS n FROM sources, unnest(topics) AS topic GROUP BY topic '
            'ORDER BY n DESC, topic LIMIT ' + size)]
        regions = [row['region'] for row in self.rows(
            'SELECT region, count(*) AS n FROM sources, unnest(regions) AS region GROUP BY region '
            'ORDER BY n DESC, region LIMIT ' + size)]
        statuses = [row['status'] for row in self.rows('SELECT DISTINCT status FROM sources ORDER BY status')]
        places = self.rows('SELECT p.id, p.label, ST_X(ST_PointOnSurface(p.geom)) AS lon, '
                           'ST_Y(ST_PointOnSurface(p.geom)) AS lat FROM (SELECT place_id, count(*) AS n '
                           'FROM finding_places GROUP BY place_id ORDER BY n DESC, place_id LIMIT ' + size + ') f '
                           'JOIN places p ON p.id = f.place_id ORDER BY f.n DESC, p.id')
        periods = [row['start'] for row in self.rows(
            'SELECT floor(lower(period)::numeric / 100)::int * 100 AS start, count(*) AS n FROM findings '
            'WHERE lower(period) IS NOT NULL GROUP BY 1 ORDER BY n DESC, 1 LIMIT 5')]
        titles = [row['word'] for row in self.rows(
            "SELECT word, count(*) AS n FROM sources, regexp_split_to_table(lower(title), '[^a-z]+') AS word "
            'WHERE length(word) >= 6 GROUP BY word ORDER BY n DESC, word LIMIT 5')]
        return dict(tags=tags, authors=authors, topics=topics, regions=regions, statuses=statuses,
                    places=places, periods=periods, titles=titles)

    @staticmethod
    def tool_arguments(master, tool):
        arguments = {Equivalence.renamed.get(key, key): value for key, value in master.items()}
        if tool == 'search' and 'groupBy' in master:
            arguments.setdefault('depth', 1)
            arguments.setdefault('samples', 0)
            return 'histogram', arguments
        return tool, arguments

    @staticmethod
    def master_arguments(found):
        reverse = {'q': 'query', 'tag': 'tags', 'author': 'authors', 'place': 'places', 'topic': 'topics'}
        return {reverse.get(key, key): value for key, value in found.items()}

    def cases(self, corpus):
        found = self.filters(corpus)
        cases = []

        def rest(group, path, query=None):
            cases.append(dict(group=group, path=path, query=query or {}))

        def tool(group, name, master):
            current, arguments = self.tool_arguments(master, name)
            cases.append(dict(group=group, tool=name, next_tool=current, master=master, next=arguments))

        for query in found:
            rest('sources', '/api/sources', query)
            rest('findings', '/api/findings', query)
            rest('geo_when', '/api/findings/page', query)
            rest('aggregate', '/api/aggregate', query)
            rest('facets', '/api/facets', {'field': 'tags', **query})
        for sort in ('relevance', 'cited', 'period', 'year', 'oldest', 'title'):
            rest('sources', '/api/sources', {'sort': sort})
            rest('sources', '/api/sources', {'sort': sort, 'q': 'bronze'})
        for page in ({'limit': 2}, {'limit': 2, 'offset': 2}, {'limit': 1, 'offset': 9}, {'limit': 100000},
                     {'limit': 0}, {'offset': 100000}, {'limit': 500, 'offset': 500}):
            rest('sources', '/api/sources', page)
            rest('geo_when', '/api/findings/page', page)
            rest('findings', '/api/findings', page)
        for invalid in self.invalid:
            cases.append(dict(group='sources', path='/api/sources', query=invalid, invalid=True))
        for word in self.words[:6]:
            rest('quick', '/api/search', {'q': word})
            rest('quick', '/api/search', {'q': word, 'limit': 1})
            rest('quick', '/api/search', {'q': word, 'limit': 100000})
        rest('quick', '/api/search')
        rest('quick', '/api/search', {'q': ''})
        for field in ('tags', 'authors', 'places', 'topics', 'status', 'provenance', 'nonsense'):
            rest('facets', '/api/facets', {'field': field})
            rest('facets', '/api/facets', {'field': field, 'limit': 1})
            rest('facets', '/api/facets', {'field': field, 'q': 'bronze'})
            for query in found[1:self.args.sample_size + 1]:
                rest('facets', '/api/facets', {'field': field, **query})
        for prefix in ('a', 'Br', 'ZZ', '%', '_'):
            for field in ('tags', 'authors', 'places', 'topics'):
                rest('facets', '/api/facets', {'field': field, 'prefix': prefix})
        for tag in corpus['tags'][:3]:
            rest('facets', '/api/facets', {'field': 'tags', 'prefix': tag[:3]})
            rest('facets', '/api/facets', {'field': 'tags', 'prefix': tag[:3].upper()})
        windows = [{'from': start, 'to': start + 600} for start in corpus['periods'][:3]] + [{}]
        for window in windows:
            for extra in ({}, {'size': 100}, {'unit': 'findings'}, {'unit': 'starts'}, {'depth': 2},
                          {'samples': 2}, {'by': 'time'}, {'by': 'region'},
                          {'by': 'region', 'asOf': -1300, 'depth': 2, 'samples': 1},
                          {'by': 'time,region', 'depth': 2}, {'by': 'region,time', 'unit': 'findings'},
                          {'by': 'region', 'depth': 3}):
                rest('aggregate', '/api/aggregate', {**window, **extra})
        for query in found[1:self.args.sample_size + 1]:
            rest('aggregate', '/api/aggregate', {'by': 'region', **query})
        for invalid in ({'by': 'nonsense'}, {'unit': 'nonsense'}, {'from': -1000000000000, 'to': 1000000000000, 'size': 1},
                        {'depth': 9}, {'samples': 99}):
            rest('aggregate', '/api/aggregate', invalid)
        for query in found:
            master = self.master_arguments(query)
            tool('mcp-search', 'search', master)
            tool('mcp-search', 'search', {**master, 'verbose': False})
            if 'title' in master:
                continue
            tool('mcp-geo_when', 'geo_when', master)
            tool('mcp-histogram', 'histogram', master)
            tool('mcp-facets', 'facets', {'field': 'tags', **master})
        for window in windows:
            master = self.master_arguments(window)
            for grouped in ({'groupBy': 'time'}, {'groupBy': 'region', 'depth': 2, 'samples': 1},
                            {'groupBy': 'time,region'}, {'groupBy': 'region,time'}):
                tool('mcp-search', 'search', {**master, **grouped})
            tool('mcp-histogram', 'histogram', {**master, 'unit': 'findings'})
        for field in ('tags', 'authors', 'places', 'topics', 'status', 'nonsense'):
            tool('mcp-facets', 'facets', {'field': field})
            tool('mcp-facets', 'facets', {'field': field, 'prefix': 'b'})
        for page in ({'limit': 2, 'offset': 1}, {'limit': 3}, {'offset': 100000}):
            tool('mcp-geo_when', 'geo_when', page)
        if corpus['places']:
            tool('mcp-geo_when', 'geo_when', {'region': corpus['places'][0]['label'],
                                              'periodStart': corpus['periods'][0] if corpus['periods'] else -1500})
        tool('mcp-search', 'search', {'groupBy': 'nonsense'})
        tool('mcp-histogram', 'histogram', {'unit': 'nonsense'})
        for statement in self.statements:
            cases.append(dict(group='query', path='/api/query', post={'sql': statement}))
        rest('schema', '/api/schema/tables')
        cases.append(dict(group='mcp-query', tool='query', next_tool='query',
                          master={'sql': self.statements[0]}, next={'body': {'sql': self.statements[0]}}))
        cases.append(dict(group='mcp-query', tool='query', next_tool='query',
                          master={'sql': 'DROP TABLE sources'}, next={'body': {'sql': 'DROP TABLE sources'}}))
        cases.append(dict(group='mcp-query', tool='schema', next_tool='schema', master={}, next={}))
        unique = list({json.dumps(case, sort_keys=True): case for case in cases}.values())
        return unique

    def read(self, side, case):
        port = self.args.master_port if side == 'master' else self.args.next_port
        base = 'http://127.0.0.1:' + str(port)
        if 'tool' in case:
            url = base + '/mcp'
            name = case['next_tool'] if side == 'next' else case['tool']
            body = json.dumps(dict(jsonrpc='2.0', id=1, method='tools/call',
                                   params=dict(name=name, arguments=case[side]))).encode()
        elif 'post' in case:
            url, body = base + case['path'], json.dumps(case['post']).encode()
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
            request = urllib.request.Request(url, data=body, headers=headers)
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
        return dict(status=status, body=self.timeless(value)), elapsed

    @staticmethod
    def timeless(value):
        if isinstance(value, dict):
            return {key: ('N' if key == 'elapsedMs' else Equivalence.timeless(item)) for key, item in value.items()}
        if isinstance(value, list):
            return [Equivalence.timeless(item) for item in value]
        if isinstance(value, str):
            return re.sub(r'· \d+ ms', '· N ms', value)
        return value

    @staticmethod
    def result(answer):
        body = answer['body']
        if not isinstance(body, dict) or not isinstance(body.get('result'), dict):
            return None
        result = body['result']
        content = result.get('content') or [{}]
        return result.get('isError') is True, content[0].get('text')

    @staticmethod
    def readable(listing):
        lines = [line for line in listing.split('\n')
                 if not any(line.startswith('- **' + table + '** ') for table in Equivalence.unlisted)]
        listed = sum(1 for line in lines if line.startswith('- **'))
        return '\n'.join(re.sub(r'^### \d+ table\(s\)$', '### ' + str(listed) + ' table(s)', line) for line in lines)

    def comparable(self, before, after, case):
        if 'tool' in case:
            master, current = self.result(before), self.result(after)
            if master is None or current is None:
                return before, after, None
            refused = isinstance(master[1], str) and master[1].startswith('_') and current[0]
            if refused and case['group'] == 'mcp-query':
                return master, master, 'migration §6: query refusals use the shared problem format'
            if refused:
                return master, master, 'migration §6: an MCP refusal in next\'s problem sentences'
            if case['tool'] == 'schema' and isinstance(master[1], str):
                return (master[0], self.readable(master[1])), current, \
                    'migration §6: the query role does not read the write log or personal tables'
            return master, current, None
        if before['status'] == after['status'] >= 400 and isinstance(after['body'], dict) and \
                'outcome' in after['body'] and isinstance(before['body'], dict) and 'problems' in before['body']:
            return before, before, 'migration §6: the wire Error {outcome, problems}'
        if case.get('invalid') and after['status'] == 400 and isinstance(after['body'], dict) and \
                after['body'].get('outcome') == 'Usage' and before['status'] in (200, 400):
            return after, after, 'migration §6: an invalid status, sort, year or box is refused'
        if case['group'] == 'schema' and isinstance(before['body'], dict):
            left = json.loads(json.dumps(before))
            left['body']['tables'] = [table for table in left['body'].get('tables', [])
                                      if table.get('name') not in self.unlisted]
            return left, after, 'migration §6: the query role does not read the write log or personal tables'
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

    def compare(self):
        self.scratch.mkdir(parents=True, exist_ok=True)
        for difference in self.scratch.glob('[0-9]*.diff'):
            difference.unlink()
        corpus = self.corpus()
        cases = self.cases(corpus)
        if self.args.groups:
            cases = [case for case in cases if case['group'] in self.args.groups]
        (self.scratch / 'cases.json').write_text(json.dumps(cases, indent=2, ensure_ascii=False) + '\n')
        totals, differences, intended = collections.Counter(), collections.Counter(), collections.Counter()
        latencies = collections.defaultdict(list)
        with (self.scratch / 'answers.jsonl').open('w') as answers:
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
                    (self.scratch / (str(number) + '.diff')).write_text(
                        json.dumps(case, ensure_ascii=False) + '\n' +
                        ''.join(difflib.unified_diff(texts[0].splitlines(True), texts[1].splitlines(True),
                                                     fromfile='master', tofile='next')))
                    print('DIFFERENT ' + str(number) + ' ' + case['group'], flush=True)
        shape = {key: len(value) for key, value in corpus.items()}
        summary = dict(corpus=shape, counts=dict(totals), differences=dict(differences), intended=dict(intended))
        summary['latency_seconds'] = {
            group: {side: {label: sorted(pair[index] for pair in times)[min(len(times) - 1, int(len(times) * quantile))]
                           for label, quantile in (('p50', .5), ('p95', .95))}
                    for index, side in enumerate(('master', 'next'))}
            for group, times in latencies.items()}
        (self.scratch / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
        print(json.dumps(summary, sort_keys=True), flush=True)
        return 1 if differences else 0

    def ready(self, side, process):
        deadline = time.monotonic() + self.args.startup_timeout
        while True:
            if process.poll() is not None:
                raise RuntimeError(side + ' exited during startup; inspect its scratch log')
            try:
                answer, _ = self.read(side, dict(path='/api/search', query={'limit': 1}))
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
    parser = argparse.ArgumentParser(
        description='M3 search read comparison on one restored test-only corpus. Raw answers stay under target/ '
                    'and drop removes them.')
    parser.add_argument('command', choices=('restore', 'master', 'next', 'compare', 'drop', 'run'))
    parser.add_argument('--backup', type=pathlib.Path)
    parser.add_argument('--pg-bin', type=pathlib.Path, default=root / 'runtime/postgres/.pixi/envs/default/bin')
    parser.add_argument('--master-server', type=pathlib.Path,
                        default=pathlib.Path.home() / 'Applications/Histmersion/bin/histmersion-server')
    parser.add_argument('--java', type=pathlib.Path)
    parser.add_argument('--classpath-file', type=pathlib.Path,
                        help='the output of sbt "show server/Runtime/fullClasspath"')
    parser.add_argument('--coursier-cache', type=pathlib.Path,
                        default=pathlib.Path.home() / 'Library/Caches/Coursier/v1')
    parser.add_argument('--scratch', type=pathlib.Path, default=root / 'target/search-read-equivalence')
    parser.add_argument('--master-port', type=int, default=18480)
    parser.add_argument('--next-port', type=int, default=18481)
    parser.add_argument('--minimum-free-gb', type=int, default=15)
    parser.add_argument('--sample-size', type=int, default=10)
    parser.add_argument('--timeout', type=int, default=120)
    parser.add_argument('--startup-timeout', type=int, default=240)
    parser.add_argument('--groups', nargs='+',
                        choices=('sources', 'findings', 'geo_when', 'aggregate', 'facets', 'quick', 'query', 'schema',
                                 'mcp-search', 'mcp-geo_when', 'mcp-histogram', 'mcp-facets', 'mcp-query'))
    args = parser.parse_args()
    if args.master_port == args.next_port or not all(1024 <= port <= 65535 and port not in (5432, 55473, 55573)
                                                     for port in (args.master_port, args.next_port)):
        parser.error('use two distinct unprivileged HTTP ports, separate from database ports')
    if args.minimum_free_gb < 15 or min(args.sample_size, args.timeout, args.startup_timeout) <= 0:
        parser.error('at least 15 GB free and positive sample/time limits are required')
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
