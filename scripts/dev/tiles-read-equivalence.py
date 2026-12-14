import argparse
import base64
import collections
import hashlib
import importlib.util
import itertools
import json
import math
import pathlib
import re
import select
import shutil
import struct
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request


spec = importlib.util.spec_from_file_location('events_equivalence', pathlib.Path(__file__).with_name('events-read-equivalence.py'))
events = importlib.util.module_from_spec(spec)
spec.loader.exec_module(events)


def coordinate(lon, lat, zoom):
    side = 1 << zoom
    angle = math.radians(max(-85.0511287798, min(85.0511287798, lat)))
    return (zoom, min(side - 1, max(0, math.floor((lon + 180) / 360 * side))),
            min(side - 1, max(0, math.floor((1 - math.log(math.tan(angle) + 1 / math.cos(angle)) / math.pi) / 2 * side))))


def quantiles(values):
    ordered = sorted(values)
    return dict({name: ordered[min(len(ordered) - 1, int(len(ordered) * q))]
                 for name, q in (('p50', .5), ('p95', .95))}, max=ordered[-1], samples=len(ordered))


def index_lists(listing):
    lines = listing.splitlines()
    return ('\n'.join(line for line in lines if ' INDEX ' not in line) + '\n',
            '\n'.join(line for line in lines if ' INDEX ' in line) + '\n')


def budget_failures(latencies):
    return [group + ':' + state for group in ('tiles-sites', 'tiles-events') if group in latencies
            for state in ('first', 'warm') if latencies[group]['next'][state]['p95'] > 100]


def varint(data, position):
    value, shift = 0, 0
    while position < len(data) and shift < 70:
        byte = data[position]
        position += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, position
        shift += 7
    raise ValueError('invalid protobuf varint')


def protobuf(data):
    fields, position = [], 0
    while position < len(data):
        tag, position = varint(data, position)
        field, wire = tag >> 3, tag & 7
        if wire == 0:
            value, position = varint(data, position)
        elif wire in (1, 2, 5):
            if wire == 2:
                length, position = varint(data, position)
            else:
                length = 8 if wire == 1 else 4
            value = data[position:position + length]
            position += length
            if len(value) != length:
                raise ValueError('truncated protobuf field')
        else:
            raise ValueError('unsupported protobuf wire type')
        fields.append((field, wire, value))
    return fields


def represented(fields):
    return [(field, wire, value.hex() if isinstance(value, bytes) else value) for field, wire, value in fields]


def tile_contents(data):
    tile = protobuf(data)
    layers = []
    for field, wire, payload in tile:
        if field == 3 and wire == 2:
            layer = protobuf(payload)
            keys = [value.hex() for number, kind, value in layer if number == 3 and kind == 2]
            values = [represented(protobuf(value)) for number, kind, value in layer if number == 4 and kind == 2]
            features = []
            for number, kind, value in layer:
                if number == 2 and kind == 2:
                    feature = protobuf(value)
                    properties = []
                    for entry, encoding, tags in feature:
                        if entry == 2 and encoding == 2:
                            indices, position = [], 0
                            while position < len(tags):
                                index, position = varint(tags, position)
                                indices.append(index)
                            if len(indices) % 2:
                                raise ValueError('odd MVT property indices')
                            properties.append([(keys[indices[i]], values[indices[i + 1]]) for i in range(0, len(indices), 2)])
                    features.append(dict(properties=properties, fields=represented([entry for entry in feature if entry[:2] != (2, 2)])))
            layers.append(dict(fields=represented([entry for entry in layer if entry[:2] not in ((2, 2), (3, 2), (4, 2))]),
                               keys=sorted(keys), values=sorted(values, key=lambda value: json.dumps(value)),
                               features=sorted(features, key=lambda value: json.dumps(value, sort_keys=True))))
    retained = represented([entry for entry in tile if entry[:2] != (3, 2)])
    return dict(fields=retained, layers=layers)


def field_fingerprint(contents):
    encoded = json.dumps(contents, sort_keys=True, separators=(',', ':')).encode()
    return hashlib.sha256(encoded).hexdigest()


def canonical_tile(data):
    return field_fingerprint(tile_contents(data))


def described_difference(before, after):
    counts, geometry, numbers = collections.Counter(), collections.Counter(), {}
    if before['fields'] != after['fields']:
        counts['tile_fields'] += 1
    if len(before['layers']) != len(after['layers']):
        counts['layers'] += 1
    for left, right in zip(before['layers'], after['layers']):
        for field in ('fields', 'keys', 'values'):
            if left[field] != right[field]:
                counts['layer_' + field] += 1
        def properties(feature):
            return {key: value for group in feature['properties'] for key, value in group}
        def identified(layer):
            return {json.dumps(properties(feature).get(b'k'.hex(), properties(feature).get(b'id'.hex()))): feature
                    for feature in layer['features']}
        first, second = identified(left), identified(right)
        counts['missing_features'] += len(first.keys() ^ second.keys())
        for key in first.keys() & second.keys():
            old, new = first[key], second[key]
            old_fields, new_fields = {(n, w): v for n, w, v in old['fields']}, {(n, w): v for n, w, v in new['fields']}
            for field in old_fields.keys() | new_fields.keys():
                if old_fields.get(field) != new_fields.get(field):
                    counts['geometry' if field == (4, 2) else 'feature_fields'] += 1
                    if field == (4, 2):
                        def point(encoded):
                            values, position = [], 0
                            data = bytes.fromhex(encoded)
                            while position < len(data):
                                value, position = varint(data, position)
                                values.append(value)
                            if len(values) == 3 and values[0] == 9:
                                return tuple((value >> 1) ^ -(value & 1) for value in values[1:])
                        old_point, new_point = point(old_fields[field]), point(new_fields[field])
                        if old_point and new_point:
                            geometry[str((new_point[0] - old_point[0], new_point[1] - old_point[1]))] += 1
            old_props, new_props = properties(old), properties(new)
            if old_props == new_props and old['properties'] != new['properties']:
                counts['property_layout'] += 1
            for field in old_props.keys() | new_props.keys():
                a, b = old_props.get(field), new_props.get(field)
                if a != b:
                    name = bytes.fromhex(field).decode('utf-8')
                    counts['property_' + name] += 1
                    if a and b and len(a) == len(b) == 1 and a[0][:2] == b[0][:2] == (3, 1):
                        x, y = (struct.unpack('<d', bytes.fromhex(value[0][2]))[0] for value in (a, b))
                        stats = numbers.setdefault(name, dict(equal_numbers=0, max_abs_delta=0.0))
                        stats['equal_numbers'] += int(x == y)
                        if math.isfinite(x) and math.isfinite(y):
                            stats['max_abs_delta'] = max(stats['max_abs_delta'], abs(x - y))
    return dict(fields=dict(counts), geometry_deltas=dict(geometry), real_values=numbers)


def encoded_varint(value):
    result = bytearray()
    while value >= 128:
        result.append((value & 127) | 128)
        value >>= 7
    result.append(value)
    return bytes(result)


def encoded_fields(fields):
    parts = []
    for field, wire, value in fields:
        parts.append(encoded_varint(field << 3 | wire))
        if wire == 0:
            parts.append(encoded_varint(value))
        elif wire == 2:
            parts.extend((encoded_varint(len(value)), value))
        else:
            parts.append(value)
    return b''.join(parts)


def reordered_tile(data, order):
    tile = protobuf(data)
    layer_data = [value for field, wire, value in tile if (field, wire) == (3, 2)]
    if len(layer_data) != 1:
        raise ValueError('the captured tile must have one layer')
    layer = protobuf(layer_data[0])
    keys = [value for field, wire, value in layer if (field, wire) == (3, 2)]
    values = [value for field, wire, value in layer if (field, wire) == (4, 2)]
    features = [protobuf(value) for field, wire, value in layer if (field, wire) == (2, 2)]
    if sorted(order) != list(range(len(features))):
        raise ValueError('invalid feature permutation')
    new_keys, new_values, new_features = [], [], []
    key_indices, value_indices = {}, {}
    for index in order:
        changed = []
        for field, wire, value in features[index]:
            if (field, wire) == (2, 2):
                tags, position = [], 0
                while position < len(value):
                    key, position = varint(value, position)
                    item, position = varint(value, position)
                    if keys[key] not in key_indices:
                        key_indices[keys[key]] = len(new_keys)
                        new_keys.append(keys[key])
                    if values[item] not in value_indices:
                        value_indices[values[item]] = len(new_values)
                        new_values.append(values[item])
                    tags.extend((key_indices[keys[key]], value_indices[values[item]]))
                changed.append((2, 2, b''.join(encoded_varint(tag) for tag in tags)))
            else:
                changed.append((field, wire, value))
        new_features.append(encoded_fields(changed))
    groups = {2: new_features, 3: new_keys, 4: new_values}
    changed_layer, emitted = [], set()
    for field, wire, value in layer:
        if wire == 2 and field in groups:
            if field not in emitted:
                changed_layer.extend((field, 2, item) for item in groups[field])
                emitted.add(field)
        else:
            changed_layer.append((field, wire, value))
    changed_tile = [(field, wire, encoded_fields(changed_layer) if (field, wire) == (3, 2) else value)
                    for field, wire, value in tile]
    return encoded_fields(changed_tile)


def captured_orders(log):
    captures = re.findall(r'MVT-PERMUTATION (\S+) ([0-9a-f]{64}) ([A-Za-z0-9+/=]+)', log)
    matched, unmatched = [], []
    for path, expected, encoded in captures:
        data = base64.b64decode(encoded, validate=True)
        layer = next(value for field, wire, value in protobuf(data) if (field, wire) == (3, 2))
        count = sum((field, wire) == (2, 2) for field, wire, _ in protobuf(layer))
        if count > 8 or reordered_tile(data, list(range(count))) != data:
            unmatched.append(path)
        elif any(hashlib.sha256(reordered_tile(data, order)).hexdigest() == expected
                 for order in itertools.permutations(range(count))):
            matched.append(path)
        else:
            unmatched.append(path)
    return dict(checked=len(captures), matched=len(matched), unmatched=unmatched)


def checked_order(checker, master, next_tile, timeout, path=None):
    coordinate = '/'.join(path.split('/')[-3:]) + ' ' if path else ''
    checker.stdin.write(coordinate + ' '.join(base64.b64encode(tile).decode('ascii') for tile in (master, next_tile)) + '\n')
    checker.stdin.flush()
    if not select.select([checker.stdout], [], [], timeout)[0]:
        raise RuntimeError('the InMemory tile-order checker timed out')
    verdict = checker.stdout.readline().strip()
    if verdict not in ('same', 'intended', 'different'):
        raise RuntimeError('the InMemory tile-order checker did not answer a verdict')
    return verdict == 'intended'


class Tiles(events.Equivalence):
    names = {side: 'histmersion_l3s11_' + side + '_test' for side in ('master', 'next')}

    def __init__(self, args):
        super().__init__(args)
        self.created = set()
        self.scratch_owned = False
        self.last_contents = {}
        self.last_tiles = {}

    def restore(self):
        if not self.args.backup.is_file():
            raise ValueError('the backup must exist')
        if shutil.disk_usage(self.root).free < self.args.minimum_free_gb * 1000000000:
            raise RuntimeError('insufficient free disk space before the two restores')
        listing = self.command([self.args.pg_bin / 'pg_restore', '-l', self.args.backup])
        wanted = {'instance', 'flyway_schema_history', 'sources', 'source_chunks', 'findings', 'finding_places',
                  'attestations', 'corrections', 'map_changes', 'site_undated_build', 'site_undated_cells'}
        tables = sorted({line.split()[6] for line in listing.splitlines() if ' TABLE DATA public ' in line
                         and (line.split()[6] in wanted or line.split()[6].startswith(('place', 'event')))})
        if not wanted.issubset(tables) or not {'places', 'place_names', 'events'}.issubset(tables):
            raise RuntimeError('the backup lacks required catalogue or map-feed tables')
        if self.args.probe_only or self.args.sites_only:
            tables.remove('place_names')
        if self.scratch.exists():
            raise RuntimeError('the scratch tree already exists; refusing to reuse it')
        self.scratch.mkdir(parents=True)
        self.scratch_owned = True
        try:
            schema, indexes = index_lists(listing)
            schema_list, index_list = self.scratch / 'schema.list', self.scratch / 'indexes.list'
            schema_list.write_text(schema)
            index_list.write_text(indexes)
            sequences = self.scratch / 'sequences.list'
            sequences.write_text('\n'.join(line for line in listing.splitlines() if ' SEQUENCE SET ' in line) + '\n')
            for database in self.names.values():
                if self.sql("SELECT datname FROM pg_database WHERE datname = '" + database + "'", 'postgres').strip():
                    raise RuntimeError('a requested test copy already exists; refusing to replace it')
                if getattr(self.args, 'template_copy', False) and database == self.names['next']:
                    self.sql('CREATE DATABASE ' + database + ' TEMPLATE ' + self.names['master'], 'postgres')
                    self.created.add(database)
                    continue
                self.sql('CREATE DATABASE ' + database, 'postgres')
                self.created.add(database)
                restore = [self.args.pg_bin / 'pg_restore', *self.connection, '-d', database,
                           '--no-owner', '--no-acl', '--exit-on-error']
                self.command([*restore, '--schema-only', '--use-list=' + str(schema_list), self.args.backup], timeout=1800)
                if database == self.names['master'] and not self.args.probe_only:
                    self.samples()
                self.command([*restore, '--data-only', '--disable-triggers',
                              *['--table=' + table for table in tables], self.args.backup], timeout=3600)
                self.command([*restore, '--data-only', '--use-list=' + str(sequences), self.args.backup], timeout=600)
                self.command([*restore, '--schema-only', '--jobs=2', '--use-list=' + str(index_list), self.args.backup], timeout=1800)
                self.sql('ANALYZE', database)
            if getattr(self.args, 'profile_sql', False):
                for database in self.names.values():
                    for setting, value in (('session_preload_libraries', "'auto_explain'"),
                                           ('auto_explain.log_min_duration', '100'),
                                           ('auto_explain.log_analyze', 'on'),
                                           ('auto_explain.log_buffers', 'on'),
                                           ('auto_explain.log_format', "'json'"),
                                           ('auto_explain.log_level', "'log'")):
                        self.sql('ALTER DATABASE ' + database + ' SET ' + setting + '=' + value, 'postgres')
            self.database = self.names['master']
        except BaseException:
            self.drop()
            raise

    def drop(self):
        for database in sorted(self.created):
            self.sql('DROP DATABASE ' + database + ' WITH (FORCE)', 'postgres')
        self.created.clear()
        if self.scratch_owned and self.scratch.exists():
            shutil.rmtree(self.scratch)
        self.scratch_owned = False
        names = ', '.join("'" + name + "'" for name in self.names.values())
        remaining = self.sql('SELECT datname FROM pg_database WHERE datname IN (' + names + ')', 'postgres').strip()
        if remaining:
            raise RuntimeError('test copies remain after cleanup')
        print('both test copies and scratch removed', flush=True)

    def server_command(self, side):
        self.database = self.names[side]
        command, env = super().server_command(side)
        env['HISTMERSION_UI_MAP_TILES_MAX_ZOOM'] = '14'
        return command, env

    def samples(self):
        self.database = self.names['master']
        density = self.rows('''WITH points AS MATERIALIZED (
            SELECT p.id, ST_X(a.pt) AS lon, ST_Y(a.pt) AS lat FROM places p
            CROSS JOIN LATERAL (SELECT CASE WHEN GeometryType(p.geom) = 'POINT' THEN p.geom ELSE ST_PointOnSurface(p.geom) END AS pt) a
            WHERE p.kind = 'site' AND p.geom IS NOT NULL), angles AS (
            SELECT lon, lat, radians(greatest(-85.0511287798, least(85.0511287798, lat))) AS angle FROM points), buckets AS (
            SELECT floor((lon + 180) / 360 * 64)::int AS x,
              floor((1 - ln(tan(angle) + 1 / cos(angle)) / pi()) / 2 * 64)::int AS y,
              count(*) AS n, percentile_cont(.5) WITHIN GROUP (ORDER BY lon) AS lon,
              percentile_cont(.5) WITHIN GROUP (ORDER BY lat) AS lat FROM angles GROUP BY 1, 2)
            SELECT x, y, n, lon, lat FROM buckets ORDER BY n DESC, x, y LIMIT 3''')
        periods = self.rows('''SELECT floor(coalesce(not_before, begin_by)::numeric / 100)::bigint * 100 AS start, count(*) AS n
            FROM events WHERE coalesce(not_before, begin_by) IS NOT NULL GROUP BY 1 ORDER BY n DESC, 1 LIMIT 2''')
        places = self.rows('''SELECT place_id AS id, count(*) AS n FROM events WHERE place_id IS NOT NULL
            GROUP BY place_id ORDER BY n DESC, place_id COLLATE "C" LIMIT 2''')
        cases = []
        seen = set()
        for layer in (('sites',) if self.args.sites_only else ('sites', 'events')):
            for area in density:
                for zoom in range(15):
                    z, x, y = coordinate(area['lon'], area['lat'], zoom)
                    variants = [{}, {'undated': True}, {'siteType': 'settlement'}]
                    for period in periods:
                        start = int(period['start'])
                        if start == 0:
                            start = 1
                        variants.extend([{'from': start, 'to': start + 99}, {'undated': True, 'from': start, 'to': start + 99}])
                    variants.extend({'place': place['id']} for place in places)
                    for query in variants:
                        path = f'/api/tiles/{layer}/{z}/{x}/{y}'
                        key = (path, tuple(sorted(query.items())))
                        if key not in seen:
                            seen.add(key)
                            cases.append(dict(group='tiles-' + layer, path=path, query=query))
        for area in ([] if self.args.sites_only else density):
            box = dict(minLon=area['lon'] - 1, maxLon=area['lon'] + 1, minLat=area['lat'] - 1, maxLat=area['lat'] + 1)
            cases.extend([dict(group='findings', path='/api/findings', query=box),
                          dict(group='events-geo', path='/api/events/geo', query={'area': ','.join(str(box[k]) for k in ('minLon', 'minLat', 'maxLon', 'maxLat'))})])
        counts = {table: self.rows('SELECT count(*) AS n FROM ' + table)[0]['n']
                  for table in ('places', 'place_names', 'events', 'findings', 'finding_places')}
        return cases, dict(rows=counts, dense_viewports=[dict(x=a['x'], y=a['y'], sites=a['n']) for a in density])

    def read(self, side, case):
        port = self.args.master_port if side == 'master' else self.args.next_port
        query = urllib.parse.urlencode({k: str(v).lower() if isinstance(v, bool) else v for k, v in case['query'].items()})
        url = f'http://127.0.0.1:{port}' + case['path'] + ('?' + query if query else '')
        started = time.monotonic()
        try:
            response = urllib.request.urlopen(urllib.request.Request(url, headers=case.get('headers', {})), timeout=self.args.timeout)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            body = response.read()
            status, tag = response.status, response.headers.get('etag', '-')
        elapsed = (time.monotonic() - started) * 1000
        answer = dict(status=status, length=len(body), sha256=hashlib.sha256(body).hexdigest(), etag=tag)
        if case['path'].startswith('/api/tiles/') and status == 200:
            self.last_tiles[side] = body
            contents = tile_contents(body)
            self.last_contents[side] = contents
            answer['feature_fields_sha256'] = field_fingerprint(contents)
        return answer, elapsed

    def compare(self):
        path = getattr(self.args, 'order_classpath_file', None)
        if path is None or self.args.probe_only:
            return self.compare_with_order(None)
        command = [str(self.args.java), '-Xmx512m', '-cp', self.runtime_classpath(path),
                   'com.histmersion.server.liveTileOrder']
        checker = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                   stderr=subprocess.DEVNULL, text=True, bufsize=1)
        try:
            return self.compare_with_order(checker)
        finally:
            checker.stdin.close()
            try:
                checker.wait(timeout=10)
            except subprocess.TimeoutExpired:
                checker.terminate()
                checker.wait(timeout=10)
            checker.stdout.close()

    def compare_with_order(self, checker):
        if self.args.probe_only:
            summary = self.invalidation()
            self.write_report(summary)
            return int(not all(result['passed'] for result in summary['cell_invalidation'].values()))
        cases, corpus = self.samples()
        latencies = collections.defaultdict(list)
        differences = collections.Counter()
        conditionals = collections.Counter()
        fields = collections.Counter()
        order_only = collections.Counter()
        approved_order = collections.Counter()
        semantic = collections.Counter()
        observed = []
        diagnostics = []
        for number, case in enumerate(cases):
            answers = {}
            times = {}
            for side in ('master', 'next'):
                first, elapsed = self.read(side, case)
                answers[side] = first
                times[side] = elapsed
                latencies[(case['group'], side, 'first')].append(elapsed)
                for _ in range(self.args.repeats):
                    warm, elapsed = self.read(side, case)
                    latencies[(case['group'], side, 'warm')].append(elapsed)
                    if warm != first:
                        differences['unstable-' + side] += 1
                if first['etag'] != '-':
                    held, _ = self.read(side, dict(case, headers={'If-None-Match': 'W/' + first['etag']}))
                    if held['status'] != 304 or held['length'] != 0:
                        conditionals[side] += 1
                if first['status'] >= 500:
                    differences['server-error-' + side] += 1
            if answers['master'] != answers['next']:
                differences[case['group']] += 1
                for field in answers['master']:
                    if answers['master'][field] != answers['next'][field]:
                        fields[case['group'] + ':' + field] += 1
                before, after = answers['master'], answers['next']
                if before.get('feature_fields_sha256') != after.get('feature_fields_sha256'):
                    semantic[case['group']] += 1
                    if before.get('feature_fields_sha256') and after.get('feature_fields_sha256'):
                        diagnostics.append(dict(case=case, difference=described_difference(self.last_contents['master'], self.last_contents['next'])))
                if before.get('feature_fields_sha256') and all(before[field] == after[field] for field in before if field not in ('sha256', 'length')):
                    order_only[case['group']] += 1
                    if checker is not None:
                        if checked_order(checker, self.last_tiles['master'], self.last_tiles['next'], self.args.timeout, case['path']):
                            approved_order[case['group']] += 1
            observed.append(dict(case=case, answers=answers, first_ms=times))
            if number % 25 == 0:
                print(f'measured {number + 1}/{len(cases)} requests and their repeated/conditional reads', flush=True)
        summary = dict(backup=self.args.backup.name, corpus=corpus, requests=len(cases), repeats=self.args.repeats,
                       differences=dict(differences), different_fields=dict(fields), conditional_failures=dict(conditionals),
                       order_only_differences=dict(order_only), semantic_differences=dict(semantic),
                       approved_order_differences=dict(approved_order),
                       field_diagnostics=diagnostics,
                       name_rows_restored=not self.args.sites_only, latency_ms={})
        for (group, side, state), values in latencies.items():
            summary['latency_ms'].setdefault(group, {}).setdefault(side, {})[state] = quantiles(values)
        summary['budget_failures'] = budget_failures(summary['latency_ms'])
        summary['slowest_first_reads'] = sorted(observed, key=lambda row: row['first_ms']['next'], reverse=True)[:12]
        if self.args.probe_after:
            summary['cell_invalidation'] = self.invalidation()['cell_invalidation']
        self.write_report(summary)
        invalid = any(not result['passed'] for result in summary.get('cell_invalidation', {}).values())
        unapproved = differences - approved_order
        return int(bool(unapproved or conditionals or summary['budget_failures'] or invalid))

    def write_report(self, report):
        self.args.report.write_text(json.dumps(report, indent=2) + '\n')
        print(json.dumps(report, sort_keys=True), flush=True)

    def invalidation(self):
        results = {}
        for side in ('master', 'next'):
            self.database = self.names[side]
            point = self.rows('''SELECT id, ST_X(ST_PointOnSurface(geom)) AS lon,
                ST_Y(ST_PointOnSurface(geom)) AS lat FROM places
                WHERE kind = 'site' AND geom IS NOT NULL AND label !~* '^\\s*(untitled|unnamed(\\s+\\w+)?)\\s*$'
                ORDER BY id COLLATE "C" LIMIT 1''')[0]
            z, x, y = coordinate(point['lon'], point['lat'], 14)
            case = dict(path=f'/api/tiles/sites/{z}/{x}/{y}', query={'undated': True})
            before, first_ms = self.read(side, case)
            cached, warm_ms = self.read(side, case)
            generation_before = self.rows("SELECT grp, sum(weight) AS generation FROM map_changes GROUP BY grp ORDER BY grp COLLATE \"C\"")
            quoted_id = "'" + point['id'].replace("'", "''") + "'"
            self.sql("UPDATE places SET label = label || ' S11 test copy' WHERE id = " + quoted_id)
            after, changed_ms = self.read(side, dict(case, headers={'If-None-Match': before['etag']}))
            held, conditional_ms = self.read(side, dict(case, headers={'If-None-Match': 'W/' + after['etag']}))
            generation_after = self.rows("SELECT grp, sum(weight) AS generation FROM map_changes GROUP BY grp ORDER BY grp COLLATE \"C\"")
            passed = (before['status'] == after['status'] == 200 and before == cached
                      and before['etag'] != after['etag'] and before['sha256'] != after['sha256']
                      and held['status'] == 304 and held['length'] == 0)
            results[side] = dict(passed=passed, before=before, after=after, conditional=held,
                                 generation_before=generation_before, generation_after=generation_after,
                                 latency_ms=dict(first=first_ms, warm=warm_ms, changed=changed_ms, conditional=conditional_ms))
        report = dict(backup=self.args.backup.name, name_rows_restored=False, cell_invalidation=results)
        return report


def main():
    root = pathlib.Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description='S11 tile and map-feed comparison on two restored copies on 55473, always dropped afterwards')
    parser.add_argument('--backup', required=True, type=pathlib.Path)
    parser.add_argument('--pg-bin', required=True, type=pathlib.Path)
    parser.add_argument('--classpath-file', required=True, type=pathlib.Path)
    parser.add_argument('--order-classpath-file', type=pathlib.Path,
                        help='export server/Test/fullClasspath to prove each differing tile with InMemory TileCell order')
    parser.add_argument('--java', required=True, type=pathlib.Path)
    parser.add_argument('--master-server', type=pathlib.Path, default=pathlib.Path.home() / 'Applications/Histmersion/bin/histmersion-server')
    parser.add_argument('--coursier-cache', type=pathlib.Path, default=pathlib.Path.home() / 'Library/Caches/Coursier/v1')
    parser.add_argument('--scratch', type=pathlib.Path, default=root / 'target/s11/live-copy')
    parser.add_argument('--report', type=pathlib.Path, default=root / 'target/s11/live-measurements.json')
    parser.add_argument('--master-port', type=int, default=18480)
    parser.add_argument('--next-port', type=int, default=18481)
    parser.add_argument('--minimum-free-gb', type=int, default=40)
    parser.add_argument('--startup-timeout', type=int, default=180)
    parser.add_argument('--timeout', type=int, default=120)
    parser.add_argument('--repeats', type=int, default=3)
    parser.add_argument('--probe-only', action='store_true', help='restore without place_names data and check a changed cell on both copies')
    parser.add_argument('--sites-only', action='store_true', help='measure sites with their full-density tables; omit unused place_names data')
    parser.add_argument('--probe-after', action='store_true', help='check a changed cell after the read measurements')
    parser.add_argument('--template-copy', action='store_true', help='clone the completed master test copy before starting either server')
    parser.add_argument('--profile-sql', action='store_true', help='log slow plans with auto_explain only for the owned test copies')
    args = parser.parse_args()
    if root / 'target' not in args.report.resolve().parents or args.report.resolve().is_relative_to(args.scratch.resolve()):
        raise ValueError('the report must stay in target/ outside the scratch tree')
    raise SystemExit(Tiles(args).run())


if __name__ == '__main__':
    main()
