import importlib.util
import base64
import hashlib
import io
import pathlib
import tempfile
import types
import unittest
from unittest import mock


spec = importlib.util.spec_from_file_location('tiles_equivalence', pathlib.Path(__file__).with_name('tiles-read-equivalence.py'))
tiles = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tiles)


def encoded(value):
    result = bytearray()
    while value >= 128:
        result.append((value & 127) | 128)
        value >>= 7
    result.append(value)
    return bytes(result)


def packed(field, data):
    return encoded(field << 3 | 2) + encoded(len(data)) + data


def fixture(order, coordinate=10, value_field=1):
    features = []
    unique = list(dict.fromkeys(order))
    for item in order:
        index = unique.index(item)
        tags = packed(2, encoded(0) + encoded(index))
        geometry = packed(4, encoded(9) + encoded(coordinate * 2) + encoded(40))
        features.append(packed(2, tags + encoded(24) + encoded(1) + geometry))
    values = b''.join(packed(4, packed(1, item.encode()) if value_field == 1 else encoded(value_field << 3) + encoded(7)) for item in unique)
    layer = packed(1, b'sites') + b''.join(features) + packed(3, b'id') + values + encoded(40) + encoded(4096) + encoded(120) + encoded(2)
    return packed(3, layer)


class TileCoordinates(unittest.TestCase):
    def test_only_the_scala_checkers_intended_verdict_approves_a_difference(self):
        for verdict, accepted in (('intended', True), ('same', False), ('different', False)):
            checker = types.SimpleNamespace(stdin=io.StringIO(), stdout=io.StringIO(verdict + '\n'))
            with mock.patch.object(tiles.select, 'select', return_value=([checker.stdout], [], [])):
                self.assertEqual(tiles.checked_order(checker, b'master', b'next', 1), accepted)
            self.assertEqual(checker.stdin.getvalue(), 'bWFzdGVy bmV4dA==\n')

    def test_missing_and_invalid_order_verdicts_fail_closed(self):
        checker = types.SimpleNamespace(stdin=io.StringIO(), stdout=io.StringIO('approved\n'))
        with mock.patch.object(tiles.select, 'select', return_value=([checker.stdout], [], [])):
            with self.assertRaisesRegex(RuntimeError, 'did not answer a verdict'):
                tiles.checked_order(checker, b'master', b'next', 1)
        with mock.patch.object(tiles.select, 'select', return_value=([], [], [])):
            with self.assertRaisesRegex(RuntimeError, 'timed out'):
                tiles.checked_order(checker, b'master', b'next', 1)

    def test_requested_coordinate_reaches_the_scala_grid_proof(self):
        checker = types.SimpleNamespace(stdin=io.StringIO(), stdout=io.StringIO('intended\n'))
        with mock.patch.object(tiles.select, 'select', return_value=([checker.stdout], [], [])):
            self.assertTrue(tiles.checked_order(checker, b'master', b'next', 1, '/api/tiles/sites/6/37/23'))
        self.assertEqual(checker.stdin.getvalue(), '6/37/23 bWFzdGVy bmV4dA==\n')

    def test_captured_hill(self):
        self.assertEqual(tiles.coordinate(34.6, 40.0, 11), (11, 1220, 775))

    def test_poles_and_dateline_stay_on_grid(self):
        for zoom in range(15):
            side = 1 << zoom
            for lon in (-180, 0, 180):
                for lat in (-90, 0, 90):
                    _, x, y = tiles.coordinate(lon, lat, zoom)
                    self.assertTrue(0 <= x < side and 0 <= y < side)

    def test_parent_contains_child(self):
        for zoom in range(14):
            _, x, y = tiles.coordinate(34.6, 40.0, zoom)
            _, child_x, child_y = tiles.coordinate(34.6, 40.0, zoom + 1)
            self.assertEqual((child_x // 2, child_y // 2), (x, y))

    def test_tail_latency(self):
        self.assertEqual(tiles.quantiles(list(range(100))), {'p50': 50, 'p95': 95, 'max': 99, 'samples': 100})
        self.assertEqual(tiles.quantiles([7]), {'p50': 7, 'p95': 7, 'max': 7, 'samples': 1})

    def test_interactive_budget_refuses_a_first_read_above_100_ms(self):
        passed = {'first': {'p95': 100}, 'warm': {'p95': 2}}
        failed = {'first': {'p95': 100.01}, 'warm': {'p95': 2}}
        self.assertEqual(tiles.budget_failures({'tiles-sites': {'next': passed}}), [])
        self.assertEqual(tiles.budget_failures({'tiles-sites': {'next': failed}}), ['tiles-sites:first'])

    def test_feature_and_dictionary_order_can_change_without_changing_fields(self):
        before, after = fixture(['alpha', 'beta']), fixture(['beta', 'alpha'])
        self.assertNotEqual(before, after)
        self.assertEqual(tiles.canonical_tile(before), tiles.canonical_tile(after))

    def test_geometry_and_value_wire_types_remain_distinct(self):
        self.assertNotEqual(tiles.canonical_tile(fixture(['alpha'], coordinate=10)),
                            tiles.canonical_tile(fixture(['alpha'], coordinate=11)))
        self.assertNotEqual(tiles.canonical_tile(fixture(['alpha'], value_field=4)),
                            tiles.canonical_tile(fixture(['alpha'], value_field=6)))

    def test_field_diagnostics_identify_a_point_delta_without_returning_values(self):
        before, after = fixture(['alpha'], coordinate=10), fixture(['alpha'], coordinate=11)
        difference = tiles.described_difference(tiles.tile_contents(before), tiles.tile_contents(after))
        self.assertEqual(difference['fields']['geometry'], 1)
        self.assertEqual(difference['geometry_deltas'], {'(1, 0)': 1})

    def test_dictionary_order_can_change_length_at_a_varint_boundary(self):
        rare = ['item_' + str(index) for index in range(129)]
        before, after = fixture(['frequent'] * 150 + rare), fixture(rare + ['frequent'] * 150)
        self.assertNotEqual(len(before), len(after))
        self.assertEqual(tiles.canonical_tile(before), tiles.canonical_tile(after))

    def test_reordering_rebuilds_first_use_dictionaries_and_preserves_identity(self):
        before, after = fixture(['alpha', 'beta']), fixture(['beta', 'alpha'])
        self.assertEqual(tiles.reordered_tile(before, [0, 1]), before)
        self.assertEqual(tiles.reordered_tile(before, [1, 0]), after)

    def test_captured_hash_proof_accepts_only_an_exact_permutation(self):
        expected = hashlib.sha256(fixture(['alpha', 'beta'])).hexdigest()
        observed = base64.b64encode(fixture(['beta', 'alpha'])).decode()
        proof = tiles.captured_orders('MVT-PERMUTATION sites/0/0/0 ' + expected + ' ' + observed)
        self.assertEqual(proof, dict(checked=1, matched=1, unmatched=[]))
        moved = base64.b64encode(fixture(['beta', 'alpha'], coordinate=11)).decode()
        proof = tiles.captured_orders('MVT-PERMUTATION sites/0/0/0 ' + expected + ' ' + moved)
        self.assertEqual(proof, dict(checked=1, matched=0, unmatched=['sites/0/0/0']))

    def test_truncated_protobuf_is_refused(self):
        with self.assertRaisesRegex(ValueError, 'truncated'):
            tiles.canonical_tile(fixture(['alpha'])[:-1])

    def test_bulk_restore_keeps_keys_and_foreign_keys_before_secondary_indexes(self):
        listing = ('1; 0 1 TABLE public places owner\n'
                   '2; 0 2 CONSTRAINT public places places_pkey owner\n'
                   '3; 0 3 INDEX public places_geom owner\n'
                   '4; 0 4 FK CONSTRAINT public events events_place_id_fkey owner\n')
        schema, indexes = tiles.index_lists(listing)
        self.assertIn('places_pkey', schema)
        self.assertIn('events_place_id_fkey', schema)
        self.assertNotIn('places_geom', schema)
        self.assertEqual(indexes, '3; 0 3 INDEX public places_geom owner\n')

    def test_cleanup_drops_only_a_copy_created_by_this_run(self):
        root = pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as temporary:
            scratch = pathlib.Path(temporary) / 'scratch'
            scratch.mkdir()
            (scratch / 'owned').write_text('fixture')
            runner = tiles.Tiles(types.SimpleNamespace(scratch=scratch))
            runner.scratch_owned = True
            statements = []
            runner.sql = lambda statement, database=None: statements.append((statement, database)) or ''
            runner.created.add(runner.names['master'])
            runner.drop()
            drops = [statement for statement, _ in statements if statement.startswith('DROP DATABASE')]
            self.assertEqual(drops, ['DROP DATABASE histmersion_l3s11_master_test WITH (FORCE)'])
            self.assertTrue(all(database == 'postgres' for _, database in statements))
            self.assertFalse(scratch.exists())
            self.assertFalse(runner.created)

    def test_cleanup_reports_a_foreign_copy_without_dropping_it(self):
        root = pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as temporary:
            runner = tiles.Tiles(types.SimpleNamespace(scratch=pathlib.Path(temporary) / 'scratch'))
            statements = []
            runner.sql = lambda statement, database=None: statements.append(statement) or runner.names['next']
            with self.assertRaisesRegex(RuntimeError, 'test copies remain'):
                runner.drop()
            self.assertFalse(any(statement.startswith('DROP DATABASE') for statement in statements))

    def test_cleanup_leaves_a_scratch_tree_owned_by_another_invocation(self):
        root = pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as temporary:
            scratch = pathlib.Path(temporary) / 'scratch'
            scratch.mkdir()
            owned_elsewhere = scratch / 'foreign'
            owned_elsewhere.write_text('fixture')
            runner = tiles.Tiles(types.SimpleNamespace(scratch=scratch))
            runner.sql = lambda statement, database=None: ''
            runner.drop()
            self.assertEqual(owned_elsewhere.read_text(), 'fixture')


if __name__ == '__main__':
    unittest.main()
