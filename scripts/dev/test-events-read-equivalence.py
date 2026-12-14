#!/usr/bin/env python3
import argparse
import importlib.util
import json
import pathlib
import tempfile
import unittest


path = pathlib.Path(__file__).with_name('events-read-equivalence.py')
spec = importlib.util.spec_from_file_location('events_read_equivalence', path)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ComparisonTest(unittest.TestCase):
    def test_json_booleans_are_distinct_from_numbers(self):
        self.assertFalse(module.Equivalence.same(dict(flag=True), dict(flag=1)))
        self.assertFalse(module.Equivalence.same([False], [0]))
        self.assertTrue(module.Equivalence.same(dict(number=1), dict(number=1.0)))

    def runner(self, scratch):
        return module.Equivalence(argparse.Namespace(scratch=pathlib.Path(scratch), sample_size=1))

    def test_scratch_must_be_inside_this_worktree_target(self):
        with self.assertRaisesRegex(ValueError, 'scratch must be a child'):
            self.runner('/tmp/events-equivalence')

    def test_exported_classpath_supports_test_directories_and_refuses_missing_entries(self):
        root = path.resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as scratch:
            directory = pathlib.Path(scratch)
            classes = directory / 'test-classes'
            classes.mkdir()
            library = directory / 'dependency.jar'
            library.touch()
            exported = directory / 'classpath.log'
            exported.write_text(f'[info] Attributed({classes})\nAttributed({library})\n')
            runner = self.runner(scratch)
            runner.args.coursier_cache = directory
            self.assertEqual(runner.runtime_classpath(exported), f'{classes}:{library}')
            exported.write_text(f'List({classes}>sha256-ignored/0, {library})\n')
            self.assertEqual(runner.runtime_classpath(exported), f'{classes}:{library}')
            library.unlink()
            with self.assertRaisesRegex(ValueError, 'no complete runtime classpath'):
                runner.runtime_classpath(exported)

    def test_bad_classpath_fails_before_the_copy_restore(self):
        root = path.resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as scratch:
            exported = pathlib.Path(scratch) / 'classpath.log'
            exported.write_text('[error] export failed\n')
            runner = self.runner(scratch)
            runner.args.classpath_file = exported
            runner.args.coursier_cache = pathlib.Path(scratch)
            runner.restore = lambda: self.fail('an invalid classpath reached the database restore')
            with self.assertRaisesRegex(ValueError, 'no complete runtime classpath'):
                runner.run()

    def test_unlisted_fields_order_and_numbers_remain_exact(self):
        runner = self.runner(path.resolve().parents[2] / 'target/equivalence-unit')
        before = dict(status=200, body=dict(items=[dict(km=1.00000001, createdAt='one'), dict(id='second')]))
        for body in (dict(items=[dict(km=1.00000002, createdAt='one'), dict(id='second')]),
                     dict(items=[dict(km=1.00000001, createdAt='two'), dict(id='second')]),
                     dict(items=[dict(id='second'), dict(km=1.00000001, createdAt='one')])):
            left, right, reason = runner.comparable(before, dict(status=200, body=body), dict(group='detail'))
            self.assertNotEqual(left, right)
            self.assertIsNone(reason)

    def test_samples_cover_each_facet_and_bound_with_mcp_projections(self):
        root = path.resolve().parents[2]
        with tempfile.TemporaryDirectory(dir=root / 'target') as scratch:
            runner = self.runner(scratch)
            event = dict(id='sample_dated', label='Sample dated', kind='battle', historicity='attested',
                         place_id='sample_place', citekey=None, not_before=-100, begin_by=None,
                         end_from=None, not_after=-90, uncertainty=5, tier='catalogue')
            undated = dict(event, id='sample_undated', kind='war', historicity='inferred',
                           not_before=None, not_after=None, uncertainty=None, tier='attested')
            imprecise = dict(event, id='sample_imprecise', uncertainty=501)
            answers = iter([[event, undated, imprecise], [dict(tag='sample_tag')],
                            [dict(id='sample_place', label='Sample place', count=3, lon=10, lat=20)],
                            [dict(start=-100, count=3)], [dict(id='sample_dated')]])
            runner.rows = lambda sql: next(answers)
            cases, corpus = runner.samples()
            self.assertEqual(corpus['categories'], dict(dated=1, undated=1, imprecise=1))
            self.assertEqual(corpus['details'], 3)
            lists = [case['query'] for case in cases if case['group'] == 'list']
            self.assertTrue({'text', 'kind', 'placeId', 'place', 'from', 'to', 'q', 'tag', 'tier',
                             'context', 'area', 'historicity', 'limit', 'offset'} <= set().union(*lists))
            self.assertIn(dict(kind='war'), lists)
            self.assertIn(dict(historicity='inferred'), lists)
            self.assertIn(dict(tier='attested'), lists)
            self.assertIn({'from': -1, 'to': -100}, lists)
            self.assertIn({'from': '', 'to': ''}, lists)
            self.assertTrue(any(case.get('master') == dict(id='sample_dated') and
                                case.get('next_tool') == 'event' for case in cases))
            self.assertTrue(any(case.get('master') == dict(id='sample_dated') and
                                case.get('next') == dict(event='sample_dated') for case in cases))

    def test_only_the_documented_error_classification_is_allowed(self):
        runner = self.runner(path.resolve().parents[2] / 'target/equivalence-unit')
        before = dict(status=404, body=dict(problems=[dict(group='NotFound', case='Entity')]))
        after = dict(status=404, body=dict(outcome='NotFound', problems=[dict(group='event', case='Missing', text='missing event')]))
        left, right, reason = runner.comparable(before, after, dict(group='missing'))
        self.assertEqual(left, right)
        self.assertIsNotNone(reason)
        after['body']['unexpected'] = True
        left, right, reason = runner.comparable(before, after, dict(group='missing'))
        self.assertNotEqual(left, right)
        self.assertIsNone(reason)
        after['body'].pop('unexpected')
        after['body']['problems'][0]['case'] = 'WrongCase'
        left, right, reason = runner.comparable(before, after, dict(group='missing'))
        self.assertNotEqual(left, right)
        self.assertIsNone(reason)

    def test_mcp_error_projection_preserves_every_other_field(self):
        runner = self.runner(path.resolve().parents[2] / 'target/equivalence-unit')
        text = "unknown status value 'open' (one of: active, agreed, conflict)"
        before = dict(status=200, body=dict(jsonrpc='2.0', id=1, result=dict(
            content=[dict(type='text', text='_' + text + '_')], isError=True,
            structuredContent=dict(problems=[dict(group='Invalid', case='Unknown')]))))
        after = json.loads(json.dumps(before))
        after['body']['result'].pop('structuredContent')
        after['body']['result']['content'][0]['text'] = text
        case = dict(group='mcp-corrections', master=dict(status='open'))
        left, right, reason = runner.comparable(before, after, case)
        self.assertEqual(left, right)
        self.assertIsNotNone(reason)
        after['body']['id'] = 2
        left, right, reason = runner.comparable(before, after, case)
        self.assertNotEqual(left, right)
        self.assertEqual(before['body']['result']['content'][0]['text'], '_' + text + '_')

    def test_non_json_error_body_is_compared_without_a_normalization(self):
        runner = self.runner(path.resolve().parents[2] / 'target/equivalence-unit')
        before = dict(status=200, body=dict(result={}))
        after = dict(status=500, body='server failed')
        left, right, reason = runner.comparable(before, after, dict(group='mcp-corrections', master=dict(status='open')))
        self.assertNotEqual(left, right)
        self.assertIsNone(reason)


if __name__ == '__main__':
    unittest.main()
