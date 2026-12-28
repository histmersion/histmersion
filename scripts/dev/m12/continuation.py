import argparse
import json
from pathlib import Path
import sys
import urllib.error
import urllib.parse
import urllib.request


SECTIONS = (
    {'name': 'goals', 'paths': ('/api/goals',), 'key': 'slug', 'fields': ('status', 'title'), 'paged': True,
     'pending': None},
    {'name': 'worklists', 'paths': ('/api/queue/acquire?all=true', '/api/queue/tasks?all=true',
                                    '/api/queue/log?all=true'),
     'key': 'id', 'fields': ('status', 'list', 'text', 'topic'), 'paged': False, 'pending': None},
    {'name': 'approvals', 'paths': ('/api/agents/approvals',), 'key': 'id', 'fields': ('status', 'kind', 'subject'),
     'paged': False, 'pending': 'M9 S8'},
    {'name': 'runs', 'paths': ('/api/agents/runs',), 'key': 'id',
     'fields': ('status', 'pipeline', 'pipelineVersion', 'resumeAt'), 'paged': False, 'pending': 'M9 S7'},
    {'name': 'managers', 'paths': ('/api/agents/managers',), 'key': 'id',
     'fields': ('kind', 'state', 'goalSlug', 'cron', 'nextTickAt'), 'paged': False, 'pending': 'M9 S11'},
    {'name': 'schedules', 'paths': ('/api/agents/schedules',), 'key': 'id',
     'fields': ('kind', 'cron', 'goalSlug', 'nextAt'), 'paged': False, 'pending': 'M9 S12'},
    {'name': 'autopilot', 'paths': ('/api/agents/autopilot',), 'key': None,
     'fields': ('enabled', 'mode', 'drainSince', 'paused', 'maxActiveGoals', 'schedulerStrategy'), 'paged': False,
     'pending': 'M9 S13'},
)
LISTS = ('items', 'goals', 'runs', 'approvals', 'managers', 'schedules', 'records')
PAGE = 200


class Absent(Exception):
    pass


def camel(name):
    head, *tail = name.split('_')
    return head + ''.join(part.capitalize() for part in tail)


def field(record, name):
    for spelling in (name, camel(name), ''.join('_' + c.lower() if c.isupper() else c for c in name)):
        if spelling in record:
            return record[spelling]
    return None


def records(document):
    if isinstance(document, list):
        return document
    if isinstance(document, dict):
        for name in LISTS:
            if isinstance(document.get(name), list):
                return document[name]
        return [document]
    raise ValueError('an answer that is neither a list nor an object')


def fetched(base, path, opener, token=None):
    headers = {'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(base.rstrip('/') + path, method='GET', headers=headers)
    try:
        with opener.open(request, timeout=30) as response:
            return json.loads(response.read().decode('utf-8'))
    except urllib.error.HTTPError as refused:
        refused.close()
        if refused.code in (404, 405, 501):
            raise Absent(path) from None
        raise


def section(base, spec, opener, token=None):
    found = []
    for path in spec['paths']:
        if spec['paged']:
            offset = 0
            while True:
                joiner = '&' if '?' in path else '?'
                page = records(fetched(base, f'{path}{joiner}limit={PAGE}&offset={offset}', opener, token))
                found.extend(page)
                if len(page) < PAGE:
                    break
                offset += PAGE
        else:
            found.extend(records(fetched(base, path, opener, token)))
    rows = {}
    for index, record in enumerate(found):
        if not isinstance(record, dict):
            raise ValueError(spec['name'] + ': a record that is not an object')
        key = 'singleton' if spec['key'] is None else str(field(record, spec['key']))
        if spec['key'] is not None and field(record, spec['key']) is None:
            raise ValueError(spec['name'] + ': a record without ' + spec['key'] + ' at ' + str(index))
        rows[key] = {name: field(record, name) for name in spec['fields']}
    return dict(sorted(rows.items()))


def snapshot(base, opener=None, token=None):
    opener = opener or urllib.request.build_opener(urllib.request.ProxyHandler({}))
    taken = {'server': base, 'sections': {}}
    for spec in SECTIONS:
        try:
            taken['sections'][spec['name']] = {'state': 'read', 'rows': section(base, spec, opener, token)}
        except Absent as missing:
            taken['sections'][spec['name']] = {'state': 'absent', 'path': str(missing)}
    return taken


def compared(before, after):
    verdicts = {}
    for spec in SECTIONS:
        name = spec['name']
        old = before['sections'].get(name, {'state': 'absent'})
        new = after['sections'].get(name, {'state': 'absent'})
        if old['state'] != 'read' or new['state'] != 'read':
            verdicts[name] = {'verdict': 'pending', 'by': spec['pending'] or 'an operation missing on one side',
                              'before': old['state'], 'after': new['state']}
            continue
        missing = sorted(set(old['rows']) - set(new['rows']))
        added = sorted(set(new['rows']) - set(old['rows']))
        changed = {key: {'before': old['rows'][key], 'after': new['rows'][key]}
                   for key in sorted(set(old['rows']) & set(new['rows'])) if old['rows'][key] != new['rows'][key]}
        verdicts[name] = {'verdict': 'pass' if not (missing or added or changed) else 'fail',
                          'rows': len(old['rows']), 'missing': missing, 'added': added, 'changed': changed}
    return verdicts


def status(verdicts, strict):
    if any(v['verdict'] == 'fail' for v in verdicts.values()):
        return 1
    if strict and any(v['verdict'] == 'pending' for v in verdicts.values()):
        return 3
    return 0


def main(argv=None, opener=None, out=sys.stdout):
    parser = argparse.ArgumentParser(
        description='The continuation snapshot of M12 (T9): read goals, work lists, approvals, runs, managers, '
                    'schedules and the autopilot through GET requests only, before the stop and after the start, '
                    'and compare the two. A section either app does not serve is pending, named by the slice that '
                    'brings it; compare exits 1 on any difference, 3 under --strict while a section is pending.')
    commands = parser.add_subparsers(dest='command', required=True)
    take = commands.add_parser('snapshot')
    take.add_argument('--server', required=True)
    take.add_argument('--out', required=True, type=Path)
    take.add_argument('--token-file', type=Path,
                      help='a file holding the API key sent as a bearer token (next refuses unauthenticated reads)')
    compare =commands.add_parser('compare')
    compare.add_argument('before', type=Path)
    compare.add_argument('after', type=Path)
    compare.add_argument('--out', type=Path)
    compare.add_argument('--strict', action='store_true')
    args = parser.parse_args(argv)
    try:
        if args.command == 'snapshot':
            scheme = urllib.parse.urlsplit(args.server).scheme
            if scheme not in ('http', 'https'):
                raise ValueError('--server must be an http(s) URL')
            if args.out.exists():
                raise ValueError('refusing to overwrite ' + str(args.out))
            token = args.token_file.read_text().strip() if args.token_file else None
            taken = snapshot(args.server, opener, token)
            args.out.write_text(json.dumps(taken, indent=2, sort_keys=True) + '\n')
            for name, part in taken['sections'].items():
                print(f"{name}: {part['state']}" + (f" ({len(part['rows'])} rows)" if part['state'] == 'read' else ''),
                      file=out)
            return 0
        verdicts = compared(json.loads(args.before.read_text()), json.loads(args.after.read_text()))
        if args.out:
            args.out.write_text(json.dumps(verdicts, indent=2, sort_keys=True) + '\n')
        for name, verdict in verdicts.items():
            detail = verdict['by'] if verdict['verdict'] == 'pending' else str(verdict['rows']) + ' rows'
            print(f"{name}: {verdict['verdict']} ({detail})", file=out)
        return status(verdicts, args.strict)
    except (ValueError, OSError, urllib.error.URLError) as failure:
        print('continuation: ' + str(failure), file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
