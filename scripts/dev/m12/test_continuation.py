import importlib.util
import io
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import tempfile
import threading
import unittest
import urllib.parse


HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('continuation', HERE / 'continuation.py')
continuation = importlib.util.module_from_spec(spec)
spec.loader.exec_module(continuation)


def goals(count):
    return [{'slug': f'goal-{n:03d}', 'status': 'planned', 'title': f'Goal {n}'} for n in range(count)]


class App:
    def __init__(self, answers):
        self.answers = answers
        self.methods = []
        self.authorizations = set()
        owner = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                owner.methods.append('GET')
                owner.authorizations.add(self.headers.get('Authorization'))
                parts = urllib.parse.urlsplit(self.path)
                query = urllib.parse.parse_qs(parts.query)
                answer = owner.answers.get(parts.path)
                if answer is None:
                    self.send_response(404)
                    self.end_headers()
                    return
                if parts.path == '/api/goals':
                    offset = int(query['offset'][0])
                    answer = {'goals': answer[offset:offset + int(query['limit'][0])]}
                body = json.dumps(answer).encode()
                self.send_response(200)
                self.send_header('Content-Type', 'application/json')
                self.end_headers()
                self.wfile.write(body)

            def do_POST(self):
                owner.methods.append('POST')
                self.send_response(405)
                self.end_headers()

        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.url = f'http://127.0.0.1:{self.server.server_address[1]}'

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class ContinuationTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)

    def served(self, answers):
        app = App(answers)
        self.addCleanup(app.close)
        return app

    def old(self):
        return {
            '/api/goals': goals(450),
            '/api/queue/acquire': {'list': 'acquire', 'items': [{'id': 1, 'status': 'open', 'text': 'Find X',
                                                                 'topic': 'bronze'}]},
            '/api/queue/tasks': {'list': 'tasks', 'items': [{'id': 2, 'status': 'done', 'text': 'Review Y'}]},
            '/api/queue/log': {'list': 'log', 'items': []},
            '/api/agents/approvals': [{'id': 7, 'status': 'pending', 'kind': 'source-edit'}],
            '/api/agents/runs': {'runs': [{'id': 'r1', 'status': 'paused', 'pipeline': 'review-article',
                                           'pipeline_version': 3}]},
            '/api/agents/managers': [{'id': 'm1', 'kind': 'watch', 'state': 'active', 'cron': '0 3 * * *'}],
            '/api/agents/schedules': [],
            '/api/agents/autopilot': {'enabled': True, 'drainSince': None},
        }

    def taken(self, app, name):
        out = self.root / name
        status = continuation.main(['snapshot', '--server', app.url, '--out', str(out)], out=io.StringIO())
        self.assertEqual(status, 0)
        return out

    def compare(self, before, after, *flags):
        out = self.root / 'verdicts.json'
        status = continuation.main(['compare', str(before), str(after), '--out', str(out), *flags],
                                   out=io.StringIO())
        return status, json.loads(out.read_text())

    def test_the_same_state_on_both_apps_passes_and_only_reads(self):
        old = self.served(self.old())
        new = self.served(self.old())
        status, verdicts = self.compare(self.taken(old, 'before.json'), self.taken(new, 'after.json'))
        self.assertEqual(status, 0)
        self.assertEqual({v['verdict'] for v in verdicts.values()}, {'pass'})
        self.assertEqual(verdicts['goals']['rows'], 450)
        self.assertEqual(set(old.methods + new.methods), {'GET'})
        self.assertEqual(old.authorizations, {None})

    def test_a_token_file_sends_the_key_on_every_read(self):
        app = self.served(self.old())
        key = self.root / 'owner.key'
        key.write_text('fixture-owner-key\n')
        status = continuation.main(['snapshot', '--server', app.url, '--out', str(self.root / 'keyed.json'),
                                    '--token-file', str(key)], out=io.StringIO())
        self.assertEqual(status, 0)
        self.assertEqual(app.authorizations, {'Bearer fixture-owner-key'})

    def test_spellings_of_a_field_compare_equal(self):
        renamed = self.old()
        renamed['/api/agents/runs'] = [{'id': 'r1', 'status': 'paused', 'pipeline': 'review-article',
                                        'pipelineVersion': 3}]
        status, verdicts = self.compare(self.taken(self.served(self.old()), 'b.json'),
                                        self.taken(self.served(renamed), 'a.json'))
        self.assertEqual(verdicts['runs']['verdict'], 'pass')
        self.assertEqual(status, 0)

    def test_lost_added_and_changed_rows_fail(self):
        after = self.old()
        after['/api/goals'] = goals(449) + [{'slug': 'goal-new', 'status': 'planned', 'title': 'New'}]
        after['/api/agents/managers'] = [{'id': 'm1', 'kind': 'watch', 'state': 'paused', 'cron': '0 3 * * *'}]
        status, verdicts = self.compare(self.taken(self.served(self.old()), 'b.json'),
                                        self.taken(self.served(after), 'a.json'))
        self.assertEqual(status, 1)
        self.assertEqual(verdicts['goals']['missing'], ['goal-449'])
        self.assertEqual(verdicts['goals']['added'], ['goal-new'])
        self.assertEqual(verdicts['managers']['changed']['m1']['after']['state'], 'paused')

    def test_a_section_one_app_does_not_serve_is_pending_by_its_slice(self):
        after = {path: answer for path, answer in self.old().items() if not path.startswith('/api/agents/')}
        before = self.taken(self.served(self.old()), 'b.json')
        later = self.taken(self.served(after), 'a.json')
        status, verdicts = self.compare(before, later)
        self.assertEqual(status, 0)
        self.assertEqual(verdicts['managers'], {'verdict': 'pending', 'by': 'M9 S11', 'before': 'read',
                                                'after': 'absent'})
        self.assertEqual(verdicts['goals']['verdict'], 'pass')
        strict, _ = self.compare(before, later, '--strict')
        self.assertEqual(strict, 3)

    def test_a_snapshot_never_overwrites_and_needs_an_http_server(self):
        existing = self.root / 'kept.json'
        existing.write_text('{}')
        app = self.served(self.old())
        self.assertEqual(continuation.main(['snapshot', '--server', app.url, '--out', str(existing)],
                                           out=io.StringIO()), 2)
        self.assertEqual(existing.read_text(), '{}')
        self.assertEqual(continuation.main(['snapshot', '--server', 'file:///etc', '--out',
                                            str(self.root / 'x.json')], out=io.StringIO()), 2)


if __name__ == '__main__':
    unittest.main()
