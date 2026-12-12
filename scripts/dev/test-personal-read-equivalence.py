#!/usr/bin/env python3
import argparse
import importlib.util
import pathlib
import tempfile
import unittest


path = pathlib.Path(__file__).with_name('personal-read-equivalence.py')
spec = importlib.util.spec_from_file_location('personal_read_equivalence', path)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
Equivalence = module.Equivalence


def runner(scratch, **extra):
    return Equivalence(argparse.Namespace(scratch=pathlib.Path(scratch), page=200, **extra))


def listed():
    return dict(items=[dict(kind='source', id='a2020_x')],
                notes=['01a269a0-fa94-72ec-8ca6-e3578b658952'], unread=dict(source=401, article=3))


def refusal(status, outcome=None):
    body = dict(problems=[dict(group='x', case='y', text='z')])
    if outcome:
        body['outcome'] = outcome
    else:
        body['code'] = None
    return dict(status=status, body=body)


class ComparisonTest(unittest.TestCase):
    target = path.resolve().parents[2] / 'target'

    def test_scratch_must_be_inside_this_worktree_target(self):
        with self.assertRaisesRegex(ValueError, 'scratch must be a child'):
            runner('/tmp/personal-equivalence')

    def test_json_booleans_are_distinct_from_numbers_and_order_is_exact(self):
        self.assertFalse(Equivalence.same(dict(read=True), dict(read=1)))
        self.assertTrue(Equivalence.same(dict(lat=1), dict(lat=1.0)))
        self.assertFalse(Equivalence.same([dict(id='a'), dict(id='b')], [dict(id='b'), dict(id='a')]))
        self.assertFalse(Equivalence.same(dict(rows=[], total=1), dict(rows=[], total=1, offset=0)))

    def test_a_refusal_compares_by_status_only_in_both_error_shapes(self):
        check = runner(self.target / 'personal-equivalence-unit')
        case = dict(group='reading', path='/api/reading', query={})
        left, right, reason = check.comparable(refusal(400), refusal(400, 'Usage'), case)
        self.assertTrue(Equivalence.same(left, right))
        self.assertIn('wire Error', reason)
        left, right, reason = check.comparable(refusal(400), dict(status=200, body=[]), case)
        self.assertFalse(Equivalence.same(left, right))
        self.assertIsNone(reason)
        left, right, reason = check.comparable(refusal(400), refusal(500, 'Fault'), case)
        self.assertFalse(Equivalence.same(left, right))

    def test_a_malformed_id_and_an_invalid_word_are_intended_only_where_the_case_says_so(self):
        check = runner(self.target / 'personal-equivalence-unit')
        malformed = dict(group='note', path='/api/notes/x', query={}, malformed=True)
        left, right, reason = check.comparable(refusal(404), refusal(400, 'Usage'), malformed)
        self.assertTrue(Equivalence.same(left, right))
        self.assertIn('UUIDs', reason)
        plain = dict(group='note', path='/api/notes/x', query={})
        left, right, reason = check.comparable(refusal(404), refusal(400, 'Usage'), plain)
        self.assertFalse(Equivalence.same(left, right))
        invalid = dict(group='bookmarks', path='/api/bookmarks', query={'kind': 'nonsense'}, invalid=True)
        left, right, reason = check.comparable(dict(status=200, body=[]), refusal(400, 'Usage'), invalid)
        self.assertTrue(Equivalence.same(left, right))
        left, right, reason = check.comparable(dict(status=200, body=[]), refusal(400, 'Fault'), invalid)
        self.assertFalse(Equivalence.same(left, right))

    def test_an_mcp_refusal_counts_only_when_master_refused_in_italics(self):
        check = runner(self.target / 'personal-equivalence-unit')
        case = dict(group='mcp-notes', tool='notes', next_tool='notes')

        def answer(text, error):
            return dict(status=200, body=dict(result=dict(isError=error, content=[dict(type='text', text=text)])))

        left, right, reason = check.comparable(answer('_unknown item kind_', True), answer('a sentence', True), case)
        self.assertTrue(Equivalence.same(left, right))
        self.assertIsNotNone(reason)
        left, right, _ = check.comparable(answer('_unknown item kind_', True), answer('_No notes._', False), case)
        self.assertFalse(Equivalence.same(left, right))
        left, right, reason = check.comparable(answer('**Notes** — 1', False), answer('**Notes** — 1 ', False), case)
        self.assertFalse(Equivalence.same(left, right))
        self.assertIsNone(reason)

    def test_cases_reach_every_read_and_page_the_whole_unread_list(self):
        with tempfile.TemporaryDirectory(dir=self.target) as scratch:
            cases = runner(scratch).cases(listed())
        groups = {case['group'] for case in cases}
        self.assertEqual(groups, {'bookmarks', 'notes', 'note', 'reading', 'unread', 'unread-pages',
                                  'mcp-bookmarks', 'mcp-notes', 'mcp-note'})
        pages = [case['query'] for case in cases if case['group'] == 'unread-pages']
        sources = sorted(page['offset'] for page in pages if page.get('kind', 'source') == 'source')
        self.assertEqual(sources, [0, 0, 200, 200, 400, 400])
        self.assertEqual(sorted(page['offset'] for page in pages if page.get('kind') == 'article'), [0])
        notes = [case for case in cases if case['group'] == 'mcp-note']
        self.assertTrue(notes and all(case['tool'] == 'notes' and case['next_tool'] == 'note' for case in notes))
        items = [case for case in cases if case['group'] == 'mcp-notes' and 'item' in case['master']]
        self.assertEqual([case['next'] for case in items], [dict(kind='source', id='a2020_x')])
        self.assertTrue(any(case.get('malformed') for case in cases))
        self.assertTrue(all(case.get('invalid') for case in cases if case.get('query', {}).get('kind') == 'nonsense'))

    def test_seeds_write_every_target_shape_and_both_reading_marks(self):
        with tempfile.TemporaryDirectory(dir=self.target) as scratch:
            writes = runner(scratch).seeds(dict(sources=['s1', 's2'], articles=['a1', 'a2'], aliases=['old1']))
        kinds = {body['target']['kind'] for method, where, body in writes if where == '/api/bookmarks'}
        self.assertEqual(kinds, set(Equivalence.kinds))
        noted = {body['target']['kind'] for method, where, body in writes if where == '/api/notes'}
        self.assertNotIn('view', noted)
        self.assertNotIn('period', noted)
        marks = [(method, where) for method, where, _ in writes if where.startswith('/api/reading')]
        self.assertIn(('PUT', '/api/reading'), marks)
        self.assertIn(('POST', '/api/reading/opened'), marks)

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
