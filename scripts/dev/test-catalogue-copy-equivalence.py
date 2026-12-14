import importlib.util
import io
import pathlib
import types
import unittest
from unittest import mock


spec = importlib.util.spec_from_file_location('copies', pathlib.Path(__file__).with_name('catalogue-copy-equivalence.py'))
copies = importlib.util.module_from_spec(spec)
spec.loader.exec_module(copies)


class Comparison(unittest.TestCase):
    def test_non_json_http_failure_retains_the_status_and_body(self):
        runner = copies.Copies.__new__(copies.Copies)
        runner.args = types.SimpleNamespace(master_port=18484, next_port=18485, timeout=1)
        reply = io.BytesIO(b'')
        reply.status = 503
        with mock.patch.object(copies.urllib.request, 'urlopen', return_value=reply):
            self.assertEqual(runner.request('next', '/api/places/example/override'), dict(status=503, body=''))

    def test_only_declared_timestamps_and_uuid_values_are_normalized(self):
        value = dict(retrievedAt='2026-12-14T01:02:03Z', updatedAt=None,
                     label='2026-12-14T01:02:03Z', createdAt='unreadable',
                     uid='00000000-0000-7000-8000-000000000001')
        self.assertEqual(copies.canonical(value), dict(retrievedAt='TS', updatedAt=None,
                         label=value['label'], createdAt='unreadable', uid='UUID'))

    def test_boolean_and_numeric_changes_are_retained(self):
        self.assertEqual(copies.canonical(dict(retrievedAt='2026-12-14 01:02:03.123+00')), dict(retrievedAt='TS'))
        self.assertEqual(copies.differing_paths(dict(flag=True), dict(flag=1)), ['/flag'])
        self.assertEqual(copies.differing_paths(dict(count=1), dict(count=2)), ['/count'])

    def test_changed_aliases_and_order_are_retained(self):
        self.assertEqual(copies.differing_paths(dict(names=['a', 'b']), dict(names=['b', 'a'])),
                         ['/names/0', '/names/1'])

    def test_missing_fields_are_retained(self):
        self.assertEqual(copies.differing_paths(dict(names=[]), {}), ['/names'])
        self.assertEqual(copies.differing_paths(dict(optional=None), {}), ['/optional'])


if __name__ == '__main__':
    unittest.main()
