#!/usr/bin/env python3
import datetime as dt
import importlib.util
import json
import pathlib
import unittest

spec = importlib.util.spec_from_file_location('acquire_reads', pathlib.Path(__file__).with_name('acquire-read-equivalence.py'))
reads = importlib.util.module_from_spec(spec)
spec.loader.exec_module(reads)


class AcquisitionReads(unittest.TestCase):
    def test_only_unchecked_due_times_within_the_request_window_are_volatile(self):
        start = dt.datetime.fromisoformat('2026-12-13T10:00:00+00:00')
        end = start + dt.timedelta(seconds=1)
        value = {'Unchecked': {'due': '2026-12-13T10:00:00.500Z'}, 'last': '2026-12-12T10:00:00Z'}
        normalized = reads.canonical(value, start, end)
        self.assertEqual(normalized['Unchecked']['due'], '<request time>')
        self.assertEqual(normalized['last'], '2026-12-12T10:00:00+00:00')
        outside = reads.canonical({'Unchecked': {'due': '2026-12-12T10:00:00Z'}}, start, end)
        self.assertEqual(outside['Unchecked']['due'], '2026-12-12T10:00:00+00:00')

    def test_summary_retains_equality_evidence_without_the_research_text(self):
        body = {'totals': {'owner': 1, 'agents': 0}, 'items': [{'text': 'synthetic private note'}]}
        result = reads.summary('/api/research/state', (200, body), (200, body))
        self.assertTrue(result['same'])
        self.assertEqual(result['master']['items'], 1)
        self.assertEqual(result['master']['sha256'], result['next']['sha256'])
        self.assertNotIn('synthetic private note', json.dumps(result))
        changed = reads.summary('/api/research/state', (200, body), (503, {}))
        self.assertFalse(changed['same'])

    def test_problem_data_projection_does_not_hide_another_difference(self):
        before = {'why': {'group': 'fixture', 'case': 'Unavailable', 'text': 'offline', 'data': {'retry': 3}}}
        after = {'why': {'group': 'fixture', 'case': 'Unavailable', 'text': 'offline'}}
        result = reads.summary('/fixture', (200, before), (200, after))
        self.assertFalse(result['same'])
        self.assertTrue(result['sameWithoutProblemData'])
        after['why']['text'] = 'another reason'
        self.assertFalse(reads.summary('/fixture', (200, before), (200, after))['sameWithoutProblemData'])


if __name__ == '__main__':
    unittest.main()
