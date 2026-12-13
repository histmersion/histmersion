#!/usr/bin/env python3
import argparse
import json
import pathlib
import re
import subprocess
import urllib.request


def write(base, method, path, body):
    request = urllib.request.Request(base + path, data=json.dumps(body).encode(), method=method,
                                     headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(request, timeout=30) as response:
        if response.status != 200:
            raise RuntimeError('the isolated master refused a synthetic prerequisite')


def main():
    parser = argparse.ArgumentParser(description='Capture A4 goal prerequisites through an isolated master on its test copy.')
    parser.add_argument('--url', default='http://127.0.0.1:18476', choices=['http://127.0.0.1:18476'])
    parser.add_argument('--database', required=True)
    parser.add_argument('--pg-bin', type=pathlib.Path, required=True)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    args = parser.parse_args()
    if not re.fullmatch(r'histmersion_[a-z0-9_]+_test', args.database):
        parser.error('the database must be a lane-specific histmersion_*_test copy on 55473')
    write(args.url, 'PUT', '/api/sources/zqwriter2001_harbour',
          {'title': 'The harbour at Zqcove', 'doi': '10.5555/zq.cited', 'year': 2001})
    write(args.url, 'PUT', '/api/goals/zqa-goal', {'title': 'Zq tin trade'})
    write(args.url, 'POST', '/api/goals/zqa-goal/links', {'kind': 'query', 'ref': 'zq tin trade'})
    write(args.url, 'POST', '/api/goals/zqa-goal/links', {'kind': 'source', 'ref': 'zqwriter2001_harbour'})
    parts = []
    for table, columns, order in [('goals', 'slug, title, status, creator', 'slug COLLATE "C"'),
                                  ('goal_links', 'goal_slug, kind, ref, creator', 'kind COLLATE "C", ref COLLATE "C"')]:
        condition = "slug = 'zqa-goal'" if table == 'goals' else "goal_slug = 'zqa-goal'"
        placeholders = ', '.join('%L' for _ in columns.split(','))
        statement = (f"SELECT format('INSERT INTO public.{table} ({columns}) VALUES ({placeholders});', "
                     f'{columns}) FROM {table} WHERE {condition} ORDER BY {order}')
        data = subprocess.check_output([str(args.pg_bin / 'psql'), '-h', '127.0.0.1', '-p', '55473',
                                        '-U', 'histmersion', '-d', args.database, '-v', 'ON_ERROR_STOP=1',
                                        '-Atc', statement], text=True)
        parts.append(data)
    args.output.write_text(''.join(parts))
    print('captured one synthetic goal and its query/source links from master')


if __name__ == '__main__':
    main()
