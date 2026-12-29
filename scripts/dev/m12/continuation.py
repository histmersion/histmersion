import argparse
import csv
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request


IN_FLIGHT = "kind = 'agent' AND status NOT IN ('done', 'failed', 'cancelled')"
SECTIONS = (
    {'name': 'runs',
     'sql': 'SELECT id::text AS key, pipeline, pipeline_version::text AS version, status, origin, '
            '(manager_id IS NOT NULL)::text AS managed, (resume_at IS NOT NULL)::text AS timed '
            'FROM jobs WHERE ' + IN_FLIGHT,
     'moves': ({'status': ('running', 'paused')}, {'status': ('running', 'paused'), 'timed': ('false', 'true')})},
    {'name': 'steps',
     'sql': 'SELECT job_id::text AS key, count(*)::text AS checkpoints, max(attempt)::text AS attempt '
            'FROM agent_steps WHERE job_id IN (SELECT id FROM jobs WHERE ' + IN_FLIGHT + ') GROUP BY job_id',
     'moves': ()},
    {'name': 'jobs',
     'sql': "SELECT id::text AS key, kind, status FROM jobs WHERE kind <> 'agent' "
            "AND status NOT IN ('done', 'failed', 'cancelled')",
     'moves': ({'status': ('running', 'paused')}, {'status': ('paused', 'queued')}, {'status': ('running', 'queued')})},
    {'name': 'approvals',
     'sql': "SELECT id::text AS key, kind, job_id, subject FROM approvals WHERE state = 'open'",
     'moves': ()},
    {'name': 'managers',
     'sql': 'SELECT id::text AS key, kind, goal_slug, state, pause_runs::text AS pause_runs, cron '
            'FROM agent_managers',
     'moves': ()},
    {'name': 'items',
     'sql': "SELECT id::text AS key, manager_id::text AS manager, kind, target, status, run_id, "
            "(hold IS NOT NULL)::text AS held FROM manager_items WHERE status IN ('active', 'pending')",
     'moves': ()},
    {'name': 'hints',
     'sql': 'SELECT id::text AS key, manager_id::text AS manager, effect FROM manager_hints WHERE retired_at IS NULL',
     'moves': ()},
    {'name': 'goals',
     'sql': 'SELECT slug AS key, status, parent_slug FROM goals',
     'moves': ()},
    {'name': 'schedules',
     'sql': "SELECT goal_slug || ' ' || kind AS key, cron, enabled::text AS enabled FROM goal_schedules",
     'moves': ()},
    {'name': 'focus',
     'sql': 'SELECT slug AS key, active::text AS active, pinned::text AS pinned, priority::text AS priority '
            'FROM goal_focus WHERE left_at IS NULL',
     'moves': ()},
    {'name': 'worklists',
     'sql': "SELECT id::text AS key, list, goal_slug FROM queue_items WHERE status = 'open'",
     'moves': ()},
    {'name': 'autopilot',
     'sql': "SELECT 'autopilot' AS key, enabled::text AS enabled, paused::text AS paused, "
            '(drain_since IS NOT NULL)::text AS draining, max_active_goals::text AS max_active_goals, '
            'scheduler_strategy FROM agent_autopilot',
     'moves': ()},
)
TERMINAL = {'done', 'failed', 'cancelled'}
INTERRUPTED = ('running', 'paused')


def rows_of(text):
    table = list(csv.DictReader(io.StringIO(text)))
    rows = {}
    for row in table:
        key = row.pop('key')
        if key in rows:
            raise ValueError('a census key is not unique: ' + key)
        rows[key] = {name: (None if value == '' else value) for name, value in row.items()}
    return dict(sorted(rows.items()))


def census(psql, dsn, run=subprocess.run):
    environment = {'PATH': '/usr/bin:/bin', 'PGOPTIONS': '-c default_transaction_read_only=on',
                   'PGCONNECT_TIMEOUT': '10', 'HOME': os.environ.get('HOME', '/'),
                   'PGPASSFILE': os.environ.get('PGPASSFILE', os.devnull)}
    taken = {'sections': {}}
    for spec in SECTIONS:
        answer = run([str(psql), '-X', '-w', '--csv', '-v', 'ON_ERROR_STOP=1', '-d', dsn, '-c',
                      spec['sql'] + ' ORDER BY 1'], env=environment, capture_output=True, text=True, timeout=600)
        if answer.returncode != 0:
            raise ValueError(spec['name'] + ': ' + answer.stderr.strip())
        taken['sections'][spec['name']] = rows_of(answer.stdout)
    return taken


def moved(spec, before, after):
    changed = {name: (before.get(name), after.get(name)) for name in set(before) | set(after)
               if before.get(name) != after.get(name)}
    return any(changed == move for move in spec['moves'])


def compared(before, after):
    verdicts = {}
    for spec in SECTIONS:
        name = spec['name']
        old = before['sections'].get(name)
        new = after['sections'].get(name)
        if old is None or new is None:
            verdicts[name] = {'verdict': 'fail', 'missing section': 'before' if old is None else 'after'}
            continue
        missing = sorted(set(old) - set(new))
        added = sorted(set(new) - set(old))
        common = sorted(set(old) & set(new))
        changed = {key: {'before': old[key], 'after': new[key]} for key in common
                   if old[key] != new[key] and not moved(spec, old[key], new[key])}
        allowed = [key for key in common if old[key] != new[key] and moved(spec, old[key], new[key])]
        verdicts[name] = {'verdict': 'pass' if not (missing or added or changed) else 'fail',
                          'rows': len(old), 'missing': missing, 'added': added, 'changed': changed,
                          'moved': allowed}
    return verdicts


def fetched(base, path, opener, token):
    headers = {'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(base.rstrip('/') + path, method='GET', headers=headers)
    with opener.open(request, timeout=30) as response:
        return json.loads(response.read().decode('utf-8'))


def readable(base, taken, opener=None, token=None):
    opener = opener or urllib.request.build_opener(urllib.request.ProxyHandler({}))
    verdicts = {}
    for key, run in taken['sections']['runs'].items():
        path = '/api/agents/runs/' + urllib.parse.quote(key, safe='') + '/status'
        try:
            served = fetched(base, path, opener, token)
        except urllib.error.HTTPError as refused:
            refused.close()
            verdicts[key] = {'verdict': 'fail', 'answer': refused.code}
            continue
        status = served.get('status')
        pipeline = served.get('pipeline')
        same = pipeline == run['pipeline'] and status not in TERMINAL and (
            status == run['status'] or (run['status'], status) == INTERRUPTED)
        verdicts[key] = {'verdict': 'pass' if same else 'fail', 'pipeline': pipeline, 'status': status,
                         'stored': {'pipeline': run['pipeline'], 'status': run['status']}}
    return verdicts


def summary(verdicts, out):
    for name, verdict in verdicts.items():
        detail = verdict.get('rows', '')
        moves = len(verdict.get('moved', []))
        print(f"{name}: {verdict['verdict']} ({detail} rows" + (f", {moves} moved as allowed" if moves else '') +
              ')', file=out)


def main(argv=None, opener=None, out=sys.stdout, run=subprocess.run):
    parser = argparse.ArgumentParser(
        description='The continuation check of M12 (T9). `census` reads the work in flight from the database with '
                    'SELECTs only, in a read-only transaction: runs, their checkpoints, one-piece jobs, open '
                    'approvals, managers, their open items and hints, goals, schedules, focus, open work-list items '
                    'and the autopilot, keyed by their ids. Both apps use the same tables, so a census taken before '
                    'the old app stops and one taken after the new app starts compare without either app\'s REST '
                    'shapes; `compare` exits 1 on a lost, added or changed row other than the moves the new app '
                    'makes at its start (an interrupted run paused). `readable` asks the new app for every run in '
                    'flight and exits 1 when one is missing, finished or of another pipeline.')
    commands = parser.add_subparsers(dest='command', required=True)
    take = commands.add_parser('census')
    take.add_argument('--psql', required=True, type=Path)
    take.add_argument('--dsn', required=True, help='a libpq connection string or URL of the database')
    take.add_argument('--out', required=True, type=Path)
    compare = commands.add_parser('compare')
    compare.add_argument('before', type=Path)
    compare.add_argument('after', type=Path)
    compare.add_argument('--out', type=Path)
    served = commands.add_parser('readable')
    served.add_argument('census', type=Path)
    served.add_argument('--server', required=True)
    served.add_argument('--token-file', type=Path,
                        help='a file holding the API key sent as a bearer token (next refuses unauthenticated reads)')
    served.add_argument('--out', type=Path)
    args = parser.parse_args(argv)
    try:
        if args.command == 'census':
            if args.out.exists():
                raise ValueError('refusing to overwrite ' + str(args.out))
            taken = census(args.psql, args.dsn, run)
            args.out.write_text(json.dumps(taken, indent=2, sort_keys=True) + '\n')
            for name, rows in taken['sections'].items():
                print(f'{name}: {len(rows)} rows', file=out)
            return 0
        if args.command == 'compare':
            verdicts = compared(json.loads(args.before.read_text()), json.loads(args.after.read_text()))
        else:
            if urllib.parse.urlsplit(args.server).scheme not in ('http', 'https'):
                raise ValueError('--server must be an http(s) URL')
            token = args.token_file.read_text().strip() if args.token_file else None
            runs = readable(args.server, json.loads(args.census.read_text()), opener, token)
            failed = sorted(key for key, verdict in runs.items() if verdict['verdict'] == 'fail')
            verdicts = {'runs': {'verdict': 'fail' if failed else 'pass', 'rows': len(runs), 'failed': failed,
                                 'answers': runs}}
        if args.out:
            args.out.write_text(json.dumps(verdicts, indent=2, sort_keys=True) + '\n')
        summary(verdicts, out)
        return 1 if any(v['verdict'] == 'fail' for v in verdicts.values()) else 0
    except (ValueError, OSError, urllib.error.URLError, subprocess.SubprocessError) as failure:
        print('continuation: ' + str(failure), file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
