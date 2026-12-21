#!/usr/bin/env python3
import os
from pathlib import Path
import subprocess
import sys


name = Path(sys.argv[0]).name
database = os.environ['M12_DATABASE']
assert database.endswith('_test')
assert os.environ['HISTMERSION_DB_URL'] == 'jdbc:postgresql://127.0.0.1:55473/' + database
assert os.environ['HISTMERSION_RUNTIME'] == 'false'
assert 'PGSERVICE' not in os.environ
assert 'HISTMERSION_TOKEN' not in os.environ
assert 'HISTMERSION_HOME' not in os.environ
root = Path(os.environ['M12_SCRATCH'])
for key, value in os.environ.items():
    if key.endswith(('_DIR', '_HOME')) or key in ('HOME', 'TMPDIR', 'HISTMERSION_CONFIG'):
        assert root in Path(value).parents, (key, value)


def sql(statement):
    return subprocess.check_output(
        ['psql', '-X', '-w', '-h', '127.0.0.1', '-p', '55473', '-U', 'histmersion',
         '-d', database, '-At', '-v', 'ON_ERROR_STOP=1', '-c', statement], text=True).strip()


if name == 'data-check':
    assert sql('SELECT count(*) FROM spans') == '3'
elif name == 'rollback-writes':
    sql("INSERT INTO owner_edits VALUES ('written-by-next')")
    (Path(os.environ['HISTMERSION_SPOOL_DIR']) / 'next-original').write_text('fixture original')
    (root / 'written-events.json').write_text('["written-by-next"]\n')
elif name.startswith('old-'):
    assert sql('SELECT value FROM owner_edits ORDER BY value') == 'written-by-next'
    assert (Path(os.environ['HISTMERSION_SPOOL_DIR']) / 'next-original').read_text() == 'fixture original'
    assert sql('SELECT period::text FROM spans ORDER BY id') == '[1,5)\n[-30,0)\n[-10000000,-200)'
elif name == 'recovery-log':
    assert sql('SELECT count(*) FROM owner_edits') == '0'
    assert not (Path(os.environ['HISTMERSION_SPOOL_DIR']) / 'next-original').exists()
    assert (root / 'written-events.json').read_text() == '["written-by-next"]\n'
    sql("INSERT INTO owner_edits VALUES ('written-by-next')")
else:
    assert sql('SELECT count(*) FROM flyway_schema_history') == '8'
    assert sql('SELECT period::text FROM spans ORDER BY id') == '[1,5)\n[-30,0)\n[-10000000,-200)'

if (Path(os.environ['M12_INPUTS']) / ('fail-' + name)).exists():
    sys.exit(9)
