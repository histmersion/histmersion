import importlib.util
import io
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import subprocess
import tempfile
import threading
import unittest


HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location('continuation', HERE / 'continuation.py')
continuation = importlib.util.module_from_spec(spec)
spec.loader.exec_module(continuation)


def tables():
    return {
        'runs': 'key,pipeline,version,status,origin,managed,timed\n'
                'r1,review-article,6,paused,manager,true,false\n'
                'r2,compile-article,2,running,manager,true,false\n'
                'r3,plan-goal,1,waiting,manager,true,false\n',
        'steps': 'key,checkpoints,attempt\nr1,12,2\nr2,4,1\nr3,3,1\n',
        'jobs': 'key,kind,status\n',
        'approvals': 'key,kind,job_id,subject\n7,goal-plan,r3,goal:bronze\n8,edge,,source:smith2001\n',
        'managers': 'key,kind,goal_slug,state,pause_runs,cron\nm1,seed:bronze,bronze,active,false,\n',
        'items': 'key,manager,kind,target,status,run_id,held\n5,m1,plan-goal,bronze,active,r3,false\n',
        'hints': 'key,manager,effect\n',
        'goals': 'key,status,parent_slug\nbronze,seeding,\ncopper,reviewed,bronze\n',
        'schedules': 'key,cron,enabled\n',
        'focus': 'key,active,pinned,priority\n',
        'worklists': 'key,list,goal_slug\n1,acquire,bronze\n2,tasks,\n',
        'autopilot': 'key,enabled,paused,draining,max_active_goals,scheduler_strategy\nautopilot,true,false,false,10,\n',
    }


class Psql:
    def __init__(self, answers):
        self.answers = answers
        self.calls = []

    def __call__(self, argv, env, capture_output, text, timeout):
        self.calls.append((argv, env))
        statement = argv[argv.index('-c') + 1]
        name = next(s['name'] for s in continuation.SECTIONS if statement.startswith(s['sql']))
        return subprocess.CompletedProcess(argv, 0, self.answers[name], '')


class App:
    def __init__(self, runs):
        self.runs = runs
        self.methods = []
        self.authorizations = set()
        owner = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                owner.methods.append('GET')
                owner.authorizations.add(self.headers.get('Authorization'))
                parts = self.path.split('/')
                run = owner.runs.get(parts[4]) if len(parts) == 6 and parts[5] == 'status' else None
                if run is None:
                    self.send_response(404)
                    self.end_headers()
                    return
                body = json.dumps(run).encode()
                self.send_response(200)
                self.send_header('Content-Type', 'application/json')
                self.end_headers()
                self.wfile.write(body)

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

    def taken(self, name, answers=None):
        out = self.root / name
        psql = Psql(answers or tables())
        status = continuation.main(['census', '--psql', '/pg/bin/psql', '--dsn', 'dbname=copy_test', '--out',
                                    str(out)], out=io.StringIO(), run=psql)
        self.assertEqual(status, 0)
        return out, psql

    def compare(self, before, after):
        out = self.root / 'verdicts.json'
        status = continuation.main(['compare', str(before), str(after), '--out', str(out)], out=io.StringIO())
        return status, json.loads(out.read_text())

    def test_the_census_reads_every_section_in_a_read_only_transaction(self):
        out, psql = self.taken('before.json')
        taken = json.loads(out.read_text())
        self.assertEqual(set(taken['sections']), {s['name'] for s in continuation.SECTIONS})
        self.assertEqual(len(psql.calls), len(continuation.SECTIONS))
        self.assertEqual(taken['sections']['runs']['r1'], {'pipeline': 'review-article', 'version': '6',
                                                           'status': 'paused', 'origin': 'manager',
                                                           'managed': 'true', 'timed': 'false'})
        self.assertEqual(taken['sections']['approvals']['8']['job_id'], None)
        for argv, env in psql.calls:
            self.assertEqual(env['PGOPTIONS'], '-c default_transaction_read_only=on')
            self.assertIn('-X', argv)
            self.assertIn('-w', argv)
            self.assertTrue(argv[argv.index('-c') + 1].endswith(' ORDER BY 1'))
            self.assertRegex(argv[argv.index('-c') + 1], r'^SELECT ')

    def test_the_same_work_in_flight_passes(self):
        before, _ = self.taken('before.json')
        after, _ = self.taken('after.json')
        status, verdicts = self.compare(before, after)
        self.assertEqual(status, 0)
        self.assertEqual({v['verdict'] for v in verdicts.values()}, {'pass'})
        self.assertEqual(verdicts['runs']['rows'], 3)

    def test_an_interrupted_run_paused_at_the_start_is_an_allowed_move(self):
        moved = tables()
        moved['runs'] = moved['runs'].replace('r2,compile-article,2,running', 'r2,compile-article,2,paused')
        status, verdicts = self.compare(self.taken('b.json')[0], self.taken('a.json', moved)[0])
        self.assertEqual(status, 0)
        self.assertEqual(verdicts['runs']['moved'], ['r2'])
        resumed = tables()
        resumed['runs'] = resumed['runs'].replace('r2,compile-article,2,running,manager,true,false',
                                                  'r2,compile-article,2,paused,manager,true,true')
        status, verdicts = self.compare(self.taken('b2.json')[0], self.taken('a2.json', resumed)[0])
        self.assertEqual((status, verdicts['runs']['moved']), (0, ['r2']), 'paused with its automatic resume')
        timed = tables()
        timed['runs'] = timed['runs'].replace('r3,plan-goal,1,waiting,manager,true,false',
                                              'r3,plan-goal,1,waiting,manager,true,true')
        status, verdicts = self.compare(self.taken('b3.json')[0], self.taken('a3.json', timed)[0])
        self.assertEqual(status, 1, 'a resume time alone is no move the start makes')

    def test_lost_added_and_changed_rows_fail(self):
        after = tables()
        after['runs'] = after['runs'].replace('r1,review-article,6,paused', 'r1,review-article,7,paused')
        after['goals'] = 'key,status,parent_slug\nbronze,seeding,\ntin,seeding,\n'
        after['approvals'] = after['approvals'].replace('7,goal-plan', '7,article-publish')
        status, verdicts = self.compare(self.taken('b.json')[0], self.taken('a.json', after)[0])
        self.assertEqual(status, 1)
        self.assertEqual(verdicts['runs']['changed']['r1']['after']['version'], '7')
        self.assertEqual(verdicts['goals']['missing'], ['copper'])
        self.assertEqual(verdicts['goals']['added'], ['tin'])
        self.assertEqual(verdicts['approvals']['changed']['7']['after']['kind'], 'article-publish')
        back = tables()
        back['runs'] = back['runs'].replace('r1,review-article,6,paused', 'r1,review-article,6,running')
        status, verdicts = self.compare(self.taken('b2.json')[0], self.taken('a2.json', back)[0])
        self.assertEqual(status, 1, 'only running → paused is a move the start may make')

    def test_a_census_never_overwrites_and_a_failed_query_is_an_error(self):
        existing = self.root / 'kept.json'
        existing.write_text('{}')
        self.assertEqual(continuation.main(['census', '--psql', 'psql', '--dsn', 'dbname=x_test', '--out',
                                            str(existing)], out=io.StringIO(), run=Psql(tables())), 2)
        self.assertEqual(existing.read_text(), '{}')

        def refused(argv, env, capture_output, text, timeout):
            return subprocess.CompletedProcess(argv, 1, '', 'relation "goal_focus" does not exist')

        self.assertEqual(continuation.main(['census', '--psql', 'psql', '--dsn', 'dbname=x_test', '--out',
                                            str(self.root / 'x.json')], out=io.StringIO(), run=refused), 2)
        self.assertFalse((self.root / 'x.json').exists())

    def test_the_new_app_serves_every_run_in_flight(self):
        census, _ = self.taken('before.json')
        app = App({'r1': {'id': 'r1', 'pipeline': 'review-article', 'status': 'paused'},
                   'r2': {'id': 'r2', 'pipeline': 'compile-article', 'status': 'paused'},
                   'r3': {'id': 'r3', 'pipeline': 'plan-goal', 'status': 'waiting'}})
        self.addCleanup(app.close)
        key = self.root / 'owner.key'
        key.write_text('fixture-owner-key\n')
        out = self.root / 'served.json'
        status = continuation.main(['readable', str(census), '--server', app.url, '--token-file', str(key),
                                    '--out', str(out)], out=io.StringIO())
        self.assertEqual(status, 0)
        self.assertEqual(set(app.methods), {'GET'})
        self.assertEqual(app.authorizations, {'Bearer fixture-owner-key'})
        app.runs['r3'] = {'id': 'r3', 'pipeline': 'plan-goal', 'status': 'failed'}
        del app.runs['r1']
        status = continuation.main(['readable', str(census), '--server', app.url, '--out', str(out)],
                                   out=io.StringIO())
        self.assertEqual(status, 1)
        self.assertEqual(json.loads(out.read_text())['runs']['failed'], ['r1', 'r3'])
        self.assertEqual(continuation.main(['readable', str(census), '--server', 'file:///etc'],
                                           out=io.StringIO()), 2)


if __name__ == '__main__':
    unittest.main()
