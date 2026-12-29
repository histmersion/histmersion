import argparse
import json
from pathlib import Path
import re
import subprocess
import sys


NAME = re.compile(r'[a-z_][a-z0-9_]*')
COLUMNS = ("SELECT c.table_name, c.column_name, c.data_type FROM information_schema.columns c "
           "JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name "
           "WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE' "
           "ORDER BY c.table_name, c.ordinal_position")


def psql(binary, dsn, statement, run=subprocess.run):
    answer = run([str(binary), '-X', '-w', '-At', '-F', '\t', '-v', 'ON_ERROR_STOP=1', '-d', dsn, '-c', statement],
                 env={'PATH': '/usr/bin:/bin', 'PGOPTIONS': '-c default_transaction_read_only=on',
                      'PGCONNECT_TIMEOUT': '10'},
                 capture_output=True, text=True, timeout=7200)
    if answer.returncode != 0:
        raise ValueError(answer.stderr.strip())
    return [line.split('\t') for line in answer.stdout.splitlines() if line]


def layout(rows):
    tables = {}
    for table, column, kind in rows:
        if not (NAME.fullmatch(table) and NAME.fullmatch(column)):
            raise ValueError('an unexpected identifier: ' + table + '.' + column)
        tables.setdefault(table, []).append((column, kind))
    return tables


def cell(column, kind):
    quoted = '"' + column + '"'
    return 'md5(' + quoted + ')' if kind == 'bytea' else quoted + '::text'


def digest_sql(table, columns):
    row = "md5(concat_ws(',', " + ', '.join('quote_nullable(' + cell(c, k) + ')' for c, k in columns) + '))'
    return ("SELECT count(*), coalesce(sum(('x' || substr(h, 1, 15))::bit(60)::bigint), 0) || '.' || "
            "coalesce(sum(('x' || substr(h, 16, 15))::bit(60)::bigint), 0) FROM (SELECT " + row +
            ' AS h FROM public."' + table + '") s')


def measured(binary, dsn, tables, shared, run=subprocess.run):
    found = {}
    for table in sorted(tables):
        columns = [(c, k) for c, k in tables[table] if c in shared.get(table, {c for c, _ in tables[table]})]
        count, digest = psql(binary, dsn, digest_sql(table, columns), run)[0]
        found[table] = {'rows': int(count), 'digest': digest, 'columns': [c for c, _ in columns]}
    return found


def compared(left, right):
    tables = {}
    for table in sorted(set(left) | set(right)):
        if table not in left or table not in right:
            tables[table] = {'verdict': 'only ' + ('right' if table not in left else 'left'),
                             'rows': (right if table not in left else left)[table]['rows']}
            continue
        same = left[table]['rows'] == right[table]['rows'] and left[table]['digest'] == right[table]['digest']
        tables[table] = {'verdict': 'equal' if same else 'differs', 'left': left[table]['rows'],
                         'right': right[table]['rows']}
    return tables


def main(argv=None, out=sys.stdout, run=subprocess.run):
    parser = argparse.ArgumentParser(
        description='Compare every table of two databases read-only: its row count and an order-free digest of its '
                    'rows over the columns both databases have (a bytea cell by its MD5). Exits 1 when a table '
                    'differs or exists on one side only, unless it is named with --expect.')
    parser.add_argument('--psql', required=True, type=Path)
    parser.add_argument('--left', required=True, help='a libpq connection string or URL')
    parser.add_argument('--right', required=True, help='a libpq connection string or URL')
    parser.add_argument('--expect', action='append', default=[],
                        help='a table whose difference is explained (repeatable); reported, not failed')
    parser.add_argument('--out', type=Path)
    args = parser.parse_args(argv)
    try:
        left_tables = layout(psql(args.psql, args.left, COLUMNS, run))
        right_tables = layout(psql(args.psql, args.right, COLUMNS, run))
        shared = {t: {c for c, _ in left_tables[t]} & {c for c, _ in right_tables[t]}
                  for t in set(left_tables) & set(right_tables)}
        verdicts = compared(measured(args.psql, args.left, left_tables, shared, run),
                            measured(args.psql, args.right, right_tables, shared, run))
        for table in shared:
            only = sorted(({c for c, _ in left_tables[table]} | {c for c, _ in right_tables[table]}) - shared[table])
            if only:
                verdicts[table]['columns on one side'] = only
        failed = sorted(t for t, v in verdicts.items() if v['verdict'] != 'equal' and t not in args.expect)
        report = {'tables': verdicts, 'equal': sum(v['verdict'] == 'equal' for v in verdicts.values()),
                  'explained': sorted(t for t, v in verdicts.items() if v['verdict'] != 'equal' and t in args.expect),
                  'failed': failed}
        if args.out:
            args.out.write_text(json.dumps(report, indent=2, sort_keys=True) + '\n')
        print(f"{report['equal']} of {len(verdicts)} tables equal; explained: {', '.join(report['explained']) or '-'}"
              f"; failed: {', '.join(failed) or '-'}", file=out)
        return 1 if failed else 0
    except (ValueError, OSError, subprocess.SubprocessError) as failure:
        print('tables: ' + str(failure), file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
