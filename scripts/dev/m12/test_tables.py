import importlib.util
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
import uuid


HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('tables', HERE / 'tables.py')
tables = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tables)


class Pure(unittest.TestCase):
    def test_an_unexpected_identifier_is_refused(self):
        self.assertEqual(tables.layout([['sources', 'citekey', 'text']]), {'sources': [('citekey', 'text')]})
        with self.assertRaises(ValueError):
            tables.layout([['sources; DROP TABLE x', 'citekey', 'text']])

    def test_a_bytea_cell_is_digested_by_its_md5(self):
        statement = tables.digest_sql('assets', [('sha256', 'text'), ('bytes', 'bytea')])
        self.assertIn('quote_nullable("sha256"::text)', statement)
        self.assertIn('quote_nullable(md5("bytes"))', statement)

    def test_tables_on_one_side_and_differing_tables_are_named(self):
        left = {'a': {'rows': 1, 'digest': 'x'}, 'b': {'rows': 2, 'digest': 'y'}, 'c': {'rows': 0, 'digest': '0'}}
        right = {'a': {'rows': 1, 'digest': 'x'}, 'b': {'rows': 2, 'digest': 'z'}, 'd': {'rows': 5, 'digest': 'w'}}
        self.assertEqual(tables.compared(left, right), {
            'a': {'verdict': 'equal', 'left': 1, 'right': 1}, 'b': {'verdict': 'differs', 'left': 2, 'right': 2},
            'c': {'verdict': 'only left', 'rows': 0}, 'd': {'verdict': 'only right', 'rows': 5}})


@unittest.skipUnless(os.environ.get('M12_TEST_PG_BIN'), 'M12_TEST_PG_BIN (the test cluster on 55473) is not set')
class FixtureDatabases(unittest.TestCase):
    def setUp(self):
        self.psql = Path(os.environ['M12_TEST_PG_BIN']) / 'psql'
        self.names = ['m12_' + uuid.uuid4().hex + '_test' for _ in range(2)]
        for name in self.names:
            self.sql('postgres', 'CREATE DATABASE ' + name + ' TEMPLATE template0')
            self.addCleanup(self.sql, 'postgres', 'DROP DATABASE ' + name)

    def sql(self, database, statement):
        subprocess.run([str(self.psql), '-X', '-w', '-h', '127.0.0.1', '-p', '55473', '-U', 'histmersion', '-d',
                        database, '-v', 'ON_ERROR_STOP=1', '-q', '-c', statement], check=True,
                       env={'PATH': '/usr/bin:/bin'})

    def dsn(self, database):
        return 'host=127.0.0.1 port=55473 user=histmersion dbname=' + database

    def test_order_free_equality_shared_columns_and_explained_differences(self):
        left, right = self.names
        self.sql(left, "CREATE TABLE notes (id int, body text, blob bytea); "
                       "INSERT INTO notes VALUES (1, 'a', '\\x00'), (2, NULL, NULL); "
                       "CREATE TABLE marks (id int); INSERT INTO marks VALUES (1); "
                       "CREATE TABLE gone (id int)")
        self.sql(right, "CREATE TABLE notes (id int, body text, blob bytea, added text DEFAULT 'new'); "
                        "INSERT INTO notes (id, body, blob) VALUES (2, NULL, NULL), (1, 'a', '\\x00'); "
                        "CREATE TABLE marks (id int); INSERT INTO marks VALUES (2); "
                        "CREATE TABLE fresh (id int)")
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        out = Path(scratch.name) / 'tables.json'
        status = tables.main(['--psql', str(self.psql), '--left', self.dsn(left), '--right', self.dsn(right),
                              '--out', str(out)], out=io.StringIO())
        report = json.loads(out.read_text())
        self.assertEqual(status, 1)
        self.assertEqual(report['tables']['notes']['verdict'], 'equal')
        self.assertEqual(report['tables']['notes']['columns on one side'], ['added'])
        self.assertEqual(report['failed'], ['fresh', 'gone', 'marks'])
        status = tables.main(['--psql', str(self.psql), '--left', self.dsn(left), '--right', self.dsn(right),
                              '--expect', 'fresh', '--expect', 'gone', '--expect', 'marks'], out=io.StringIO())
        self.assertEqual(status, 0)


if __name__ == '__main__':
    unittest.main()
