#!/usr/bin/env python3
import argparse
import datetime as dt
import difflib
import hashlib
import json
import os
import pathlib
import sys
import urllib.error
import urllib.parse
import urllib.request


def instant(value):
    if not isinstance(value, str):
        return None
    try:
        parsed = dt.datetime.fromisoformat(value.replace('Z', '+00:00'))
    except ValueError:
        return None
    return parsed if parsed.tzinfo else None


def canonical(value, start, end):
    if isinstance(value, list):
        return [canonical(item, start, end) for item in value]
    if isinstance(value, dict):
        out = {key: canonical(item, start, end) for key, item in value.items()}
        unchecked = out.get('Unchecked')
        if isinstance(unchecked, dict):
            due = instant(unchecked.get('due'))
            if due and start <= due <= end:
                unchecked['due'] = '<request time>'
        return out
    parsed = instant(value)
    return parsed.astimezone(dt.timezone.utc).isoformat() if parsed else value


def read(base, endpoint, token):
    start = dt.datetime.now(dt.timezone.utc)
    request = urllib.request.Request(base.rstrip('/') + endpoint)
    if token:
        request.add_header('Authorization', 'Bearer ' + token)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            status, body = response.status, response.read().decode('utf-8')
    except urllib.error.HTTPError as error:
        status, body = error.code, error.read().decode('utf-8')
    end = dt.datetime.now(dt.timezone.utc)
    value = json.loads(body)
    if isinstance(value, dict) and 'totals' in value and 'items' in value:
        value.pop('at', None)
    return status, canonical(value, start, end)


def summary(endpoint, before, after):
    def without_problem_data(value):
        if isinstance(value, list):
            return [without_problem_data(item) for item in value]
        if isinstance(value, dict):
            problem = {'group', 'case', 'text'}.issubset(value)
            return {key: without_problem_data(item) for key, item in value.items()
                    if not (problem and key == 'data')}
        return value

    def side(response):
        status, body = response
        encoded = json.dumps(body, ensure_ascii=False, sort_keys=True).encode()
        result = {'status': status, 'sha256': hashlib.sha256(encoded).hexdigest()}
        if isinstance(body, dict) and 'totals' in body:
            result['totals'] = body['totals']
            result['items'] = len(body.get('items', []))
        if isinstance(body, dict) and 'attempts' in body:
            result['attempts'] = len(body['attempts'])
        return result
    return {'endpoint': endpoint, 'same': before == after,
            'sameWithoutProblemData': (before[0], without_problem_data(before[1])) ==
                                      (after[0], without_problem_data(after[1])),
            'master': side(before), 'next': side(after)}


def main():
    parser = argparse.ArgumentParser(description='Compare acquisition research reads on two isolated scratch-copy servers.')
    parser.add_argument('--master-url', default='http://127.0.0.1:18476')
    parser.add_argument('--next-url', default='http://127.0.0.1:18477')
    parser.add_argument('--ids-file', type=pathlib.Path, required=True)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    parser.add_argument('--summary-only', action='store_true')
    args = parser.parse_args()
    ids = [int(line.strip()) for line in args.ids_file.read_text().splitlines() if line.strip()]
    if any(item <= 0 for item in ids):
        parser.error('acquisition ids must be positive integers')
    for base in (args.master_url, args.next_url):
        url = urllib.parse.urlparse(base)
        if url.scheme != 'http' or url.hostname not in ('127.0.0.1', 'localhost') or url.port not in (18476, 18477):
            parser.error('use the isolated lane-2 HTTP servers on loopback ports 18476 and 18477')
    args.output.mkdir(parents=True, exist_ok=True)
    endpoints = ['/api/research/state', '/api/research/state?kind=acquisition',
                 '/api/research/state?kind=acquisition&who=owner',
                 '/api/research/state?kind=acquisition&who=agents']
    endpoints += ['/api/research/state/acquisitions/' + str(item) for item in sorted(set(ids))]
    failed = 0
    results = []
    for number, endpoint in enumerate(endpoints):
        before = read(args.master_url, endpoint, os.environ.get('HISTMERSION_MASTER_TOKEN'))
        after = read(args.next_url, endpoint, os.environ.get('HISTMERSION_NEXT_TOKEN'))
        results.append(summary(endpoint, before, after))
        if args.summary_only:
            failed += before != after
            print(('SAME ' if before == after else 'DIFFERENT ') + endpoint)
            continue
        texts = [json.dumps({'status': status, 'body': body}, ensure_ascii=False, indent=2, sort_keys=True) + '\n'
                 for status, body in (before, after)]
        for side, text in zip(('master', 'next'), texts):
            (args.output / (str(number) + '-' + side + '.json')).write_text(text)
        if before != after:
            failed += 1
            difference = ''.join(difflib.unified_diff(texts[0].splitlines(True), texts[1].splitlines(True),
                                                     fromfile='master', tofile='next'))
            (args.output / (str(number) + '.diff')).write_text(endpoint + '\n' + difference)
            print('DIFFERENT ' + endpoint)
        else:
            print('SAME ' + endpoint)
    (args.output / 'summary.json').write_text(json.dumps(results, indent=2, sort_keys=True) + '\n')
    print(str(len(endpoints)) + ' reads; ' + str(failed) + ' differences')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
