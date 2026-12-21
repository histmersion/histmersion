import importlib.util
from pathlib import Path
import unittest


spec = importlib.util.spec_from_file_location('retirement', Path(__file__).with_name('OracleRetirement.py'))
retirement = importlib.util.module_from_spec(spec)
spec.loader.exec_module(retirement)


class OracleRetirementTests(unittest.TestCase):
    def test_inventory_includes_indirect_and_unconventionally_named_readers(self):
        files = {'modules/a/test/Helper.scala': 'read("oracle/capture.bin")',
                 'modules/a/test/ProjectionSuite.scala': 'Helper.check()',
                 'modules/a/test/AnotherSuite.scala': 'ProjectionSuite.run()',
                 'modules/a/test/KeepSuite.scala': 'property()',
                 'modules/a/test/resources/oracle/capture.bin': 'not opened',
                 'modules/a/test/resources/traffic/ai.txt': 'not opened',
                 'scripts/dev/a-capture.patch': 'not opened'}
        found = retirement.inventory(files, files.__getitem__)
        self.assertIn('modules/a/test/AnotherSuite.scala', found)
        self.assertIn('modules/a/test/resources/oracle/capture.bin', found)
        self.assertIn('modules/a/test/resources/traffic/ai.txt', found)
        self.assertIn('scripts/dev/a-capture.patch', found)
        self.assertNotIn('modules/a/test/KeepSuite.scala', found)

    def test_uncertified_entries_are_explicit_and_deterministic(self):
        self.assertEqual(retirement.render({'z': 'oracle-file', 'a': 'replay-suite'}, {}, set(), None),
                         'path\tkind\tlasting_test\tlaw\na\treplay-suite\tneeds a law\t'
                         'not certified; audit the cases before removal\nz\toracle-file\tneeds a law\t'
                         'not certified; audit the cases before removal\n')

    def test_coverage_requires_real_case_and_cannot_point_to_a_replay(self):
        entries = {'answer': 'oracle-file'}
        for test, law in (('MissingSuite.scala', 'round trip'),
                          ('ReplaySuite.scala', 'round trip'), ('LawSuite.scala', 'missing case')):
            with self.subTest(test=test, law=law), self.assertRaises(ValueError):
                retirement.render(entries, {'answer': {'test': test, 'law': law}},
                                  {'ReplaySuite.scala', 'LawSuite.scala'}, lambda _: 'round trip')
        self.assertIn('LawSuite.scala\tround trip', retirement.render(
            entries, {'answer': {'test': 'LawSuite.scala', 'law': 'round trip'}},
            {'LawSuite.scala'}, lambda _: 'round trip'))


if __name__ == '__main__':
    unittest.main()
