#!/usr/bin/env python3
import argparse
import importlib.util
import pathlib
import tempfile
import unittest


path = pathlib.Path(__file__).with_name('search-read-equivalence.py')
spec = importlib.util.spec_from_file_location('search_read_equivalence', path)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
Equivalence = module.Equivalence


def runner(scratch, **extra):
    return Equivalence(argparse.Namespace(scratch=pathlib.Path(scratch), sample_size=2, **extra))


def corpus():
    return dict(tags=['bronze-age', 'trade'], authors=['Doe, Jane'], topics=['metallurgy'], regions=['Levant'],
                statuses=['contested', 'current'], periods=[-1300],
                places=[dict(id='p_one', label='One', lon=10.0, lat=20.0),
                        dict(id='p_two', label='Two', lon=None, lat=None)],
                titles=['bronze'])


class ComparisonTest(unittest.TestCase):
    target = path.resolve().parents[2] / 'target'

    def test_json_booleans_are_distinct_from_numbers(self):
        self.assertFalse(Equivalence.same(dict(flag=True), dict(flag=1)))
        self.assertFalse(Equivalence.same([False], [0]))
        self.assertTrue(Equivalence.same(dict(number=1), dict(number=1.0)))

    def test_scratch_must_be_inside_this_worktree_target(self):
        with self.assertRaisesRegex(ValueError, 'scratch must be a child'):
            runner('/tmp/search-equivalence')

    def test_order_and_values_remain_exact(self):
        check = runner(self.target / 'search-equivalence-unit')
        before = dict(status=200, body=dict(hits=[dict(citekey='a'), dict(citekey='b')], total=2))
        for body in (dict(hits=[dict(citekey='b'), dict(citekey='a')], total=2),
                     dict(hits=[dict(citekey='a'), dict(citekey='b')], total=3)):
            left, right, reason = check.comparable(before, dict(status=200, body=body), dict(group='sources'))
            self.assertFalse(Equivalence.same(left, right))
            self.assertIsNone(reason)

    def test_only_a_refusal_in_both_new_and_old_error_shapes_compares_by_status(self):
        check = runner(self.target / 'search-equivalence-unit')
        master = dict(status=400, body=dict(code=None, problems=[dict(group='Invalid', case='Unknown', text='x')]))
        current = dict(status=400, body=dict(outcome='Usage', problems=[dict(group='request', case='Unreadable')]))
        left, right, reason = check.comparable(master, current, dict(group='facets'))
        self.assertTrue(Equivalence.same(left, right))
        self.assertIn('wire Error', reason)
        left, right, reason = check.comparable(master, dict(current, status=404), dict(group='facets'))
        self.assertFalse(Equivalence.same(left, right))
        self.assertIsNone(reason)

    def test_an_mcp_refusal_counts_only_when_master_refused_in_italics(self):
        check = runner(self.target / 'search-equivalence-unit')
        case = dict(group='mcp-facets', tool='facets', next_tool='facets')

        def answer(text, error):
            return dict(status=200, body=dict(result=dict(isError=error, content=[dict(type='text', text=text)])))

        left, right, reason = check.comparable(answer('_unknown field_', True), answer('field is unknown', True), case)
        self.assertTrue(Equivalence.same(left, right))
        self.assertIsNotNone(reason)
        left, right, reason = check.comparable(answer('_unknown field_', True), answer('a listing', False), case)
        self.assertFalse(Equivalence.same(left, right))
        left, right, reason = check.comparable(answer('# Tags', False), answer('# Tags ', False), case)
        self.assertFalse(Equivalence.same(left, right))
        self.assertIsNone(reason)

    def test_the_schema_leaves_out_only_the_tables_the_query_role_may_not_read(self):
        check = runner(self.target / 'search-equivalence-unit')
        master = dict(status=200, body=dict(tables=[dict(name='log_writes'), dict(name='read_marks'),
                                                     dict(name='sources')]))
        left, right, _ = check.comparable(master, dict(status=200, body=dict(tables=[dict(name='sources')])),
                                          dict(group='schema'))
        self.assertTrue(Equivalence.same(left, right))
        left, right, _ = check.comparable(master, dict(status=200, body=dict(tables=[])), dict(group='schema'))
        self.assertFalse(Equivalence.same(left, right))

    def test_the_schema_tool_listing_drops_the_unreadable_tables_and_recounts(self):
        listing = ('### 3 table(s)\n\n- **bookmarks** (table) — id uuid\n- **log_writes** (table) — seq bigint\n'
                   '- **sources** (table) — citekey text')
        self.assertEqual(Equivalence.readable(listing), '### 1 table(s)\n\n- **sources** (table) — citekey text')
        self.assertEqual(Equivalence.readable('### 1 table(s)\n\n- **sources_x** (table) — a text'),
                         '### 1 table(s)\n\n- **sources_x** (table) — a text')

    def test_measured_milliseconds_are_masked_and_nothing_else(self):
        self.assertEqual(Equivalence.timeless(dict(elapsedMs=12, rows=[['12']])), dict(elapsedMs='N', rows=[['12']]))
        self.assertEqual(Equivalence.timeless('### 2 row(s) · 31 ms'), '### 2 row(s) · N ms')
        self.assertEqual(Equivalence.timeless('31 ms'), '31 ms')

    def test_master_tool_arguments_take_next_names_and_grouping_moves_to_histogram(self):
        self.assertEqual(Equivalence.tool_arguments({'query': 'tin', 'tags': ['a'], 'periodStart': -1500}, 'geo_when'),
                         ('geo_when', {'q': 'tin', 'tag': ['a'], 'from': -1500}))
        self.assertEqual(Equivalence.tool_arguments({'groupBy': 'region', 'depth': 2}, 'search'),
                         ('histogram', {'by': 'region', 'depth': 2, 'samples': 0}))
        self.assertEqual(Equivalence.master_arguments({'q': 'x', 'place': ['p'], 'from': 1}),
                         {'query': 'x', 'places': ['p'], 'from': 1})

    def test_the_filters_cover_every_search_parameter(self):
        found = Equivalence.filters(corpus())
        keys = set().union(*found)
        self.assertTrue({'q', 'tag', 'author', 'place', 'topic', 'status', 'yearFrom', 'yearTo', 'from', 'to',
                         'minLon', 'minLat', 'maxLon', 'maxLat', 'title'} <= keys)
        self.assertIn({'minLon': 170, 'minLat': -25, 'maxLon': -170, 'maxLat': -10}, found)
        self.assertIn({'place': ['p_one', 'p_two']}, found)

    def test_cases_reach_every_endpoint_and_tool(self):
        with tempfile.TemporaryDirectory(dir=self.target) as scratch:
            cases = runner(scratch).cases(corpus())
        groups = {case['group'] for case in cases}
        self.assertEqual(groups, {'sources', 'findings', 'geo_when', 'aggregate', 'facets', 'quick', 'query', 'schema',
                                  'mcp-search', 'mcp-geo_when', 'mcp-histogram', 'mcp-facets', 'mcp-query'})
        grouped = [case for case in cases if case.get('tool') == 'search' and 'groupBy' in case['master']]
        self.assertTrue(grouped and all(case['next_tool'] == 'histogram' for case in grouped))

    def test_the_classpath_is_read_from_sbt_show_and_refuses_a_missing_entry(self):
        with tempfile.TemporaryDirectory(dir=self.target) as scratch:
            jar = pathlib.Path(scratch) / 'cache/a.jar'
            jar.parent.mkdir()
            jar.touch()
            check = runner(scratch, coursier_cache=pathlib.Path(scratch) / 'cache')
            shown = '[info] * Attributed(${CSR_CACHE}/a.jar)\n'
            self.assertEqual(check.classpath(shown), str(jar))
            with self.assertRaisesRegex(ValueError, 'no complete runtime classpath'):
                check.classpath(shown + '[info] * Attributed(${CSR_CACHE}/b.jar>sha256-0/1)\n')


if __name__ == '__main__':
    unittest.main()
