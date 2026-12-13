import importlib.util
import json
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "NormalizeM8Capture.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class NormalizeM8CaptureTest(unittest.TestCase):
    def test_only_exact_synthetic_roots_are_bound(self):
        self.assertEqual(m8.bound(b'{"path":"/fixture-root/data"}', ["/fixture-root"]),
                         b'{"path":"M8_FIXTURE_ROOT/data"}')
        self.assertEqual(m8.bound(b"ordinary text and bytes\x00\xff", ["/fixture-root"]),
                         b"ordinary text and bytes\x00\xff")

    def test_binary_data_cannot_be_rewritten_as_text(self):
        with self.assertRaises(UnicodeDecodeError):
            m8.bound(b"\xff/fixture-root", ["/fixture-root"])

    def test_longer_roots_take_precedence(self):
        self.assertEqual(m8.bound(b"/fixture-root/nested/data", ["/fixture-root", "/fixture-root/nested"]),
                         b"M8_FIXTURE_ROOT/data")

    def test_function_comments_are_removed_without_changing_stored_text(self):
        stored = b"INSERT INTO t VALUES ('line one\n-- this is data\nline three', $$-- also data$$);\n"
        function = (b"CREATE FUNCTION f() RETURNS text LANGUAGE plpgsql AS $fn$\n"
                    b"BEGIN\n  -- this is code commentary\n  RETURN '-- this is still data';\nEND\n$fn$;\n")
        result, changes = m8.sql_functions(stored + function)
        self.assertTrue(result.startswith(stored))
        self.assertNotIn(b"-- this is code commentary", result)
        self.assertIn(b"RETURN '-- this is still data'", result)
        self.assertEqual(len(changes), 1)

    def test_only_sql_language_bodies_are_executable(self):
        data = b"CREATE FUNCTION f() RETURNS text LANGUAGE c AS $fn$-- library body$fn$;\n"
        result, changes = m8.sql_functions(data)
        self.assertEqual(result, data)
        self.assertEqual(changes, [])

    def test_function_syntax_inside_a_stored_value_is_untouched(self):
        data = b"INSERT INTO t VALUES ('\nCREATE FUNCTION f() RETURNS text LANGUAGE sql AS $$-- data$$;\n');\n"
        result, changes = m8.sql_functions(data)
        self.assertEqual(result, data)
        self.assertEqual(changes, [])


if __name__ == "__main__":
    unittest.main()
