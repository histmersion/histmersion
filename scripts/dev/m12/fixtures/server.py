#!/usr/bin/env python3
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer


def sql(statement):
    return subprocess.check_output(
        ['psql', '-X', '-w', '-h', '127.0.0.1', '-p', '55473', '-U', 'histmersion',
         '-d', os.environ['M12_DATABASE'], '-At', '-v', 'ON_ERROR_STOP=1', '-c', statement],
        text=True).strip()


if sys.argv[1:2] == ['--data-check']:
    url, report = sys.argv[2], Path(sys.argv[3])
    user = re.search(r'[?&]user=([a-z0-9_]+)', url).group(1)
    assert user.startswith('m12_reader_'), url
    assert url.startswith('jdbc:postgresql://127.0.0.1:55473/' + os.environ['M12_DATABASE'] + '?'), url
    wrong = subprocess.check_output(
        ['psql', '-X', '-w', '-h', '127.0.0.1', '-p', '55473', '-U', user, '-d', os.environ['M12_DATABASE'],
         '-At', '-v', 'ON_ERROR_STOP=1', '-c',
         'SELECT id FROM spans WHERE lower(period) = 0 OR upper(period) = 1 OR lower(period) < -10000000 ORDER BY id'],
        text=True).split()
    problems = [{'kind': 'CorrectableSpan', 'table': 'spans', 'key': key} for key in wrong]
    if (Path(os.environ['M12_INPUTS']) / 'refused-row').exists():
        problems.append({'kind': 'Refused', 'table': 'spans'})
    report.write_text(json.dumps({'problems': problems, 'verdict': 'Problems' if problems else 'Clean'}))
    sys.exit(2 if problems else 0)

if sys.argv[1:] == ['--correct-spans']:
    sql("UPDATE spans SET period = int8range(GREATEST(CASE WHEN lower(period) = 0 THEN 1 "
        "ELSE lower(period) END, -10000000), CASE WHEN upper(period) = 1 THEN 0 "
        "ELSE upper(period) END, '[)')")
    sys.exit(0)

if Path(sys.argv[0]).name == 'next-server':
    sql((Path(os.environ['M12_INPUTS']) / 'v117.sql').read_text() +
        "INSERT INTO flyway_schema_history VALUES (8, '117', true);")
else:
    assert sql("SELECT count(*) FROM flyway_schema_history WHERE version = '117'") == '0'


for name in ('owner.key', 'mcp.key'):
    key = Path(os.environ['HISTMERSION_CONFIG']).parent / name
    if not key.exists():
        key.write_text('fixture-' + name.split('.')[0] + '-key\n')
        key.chmod(0o600)


class Health(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps({'status': 'ok'}).encode())


HTTPServer(('127.0.0.1', int(os.environ['HISTMERSION_PORT'])), Health).serve_forever()
