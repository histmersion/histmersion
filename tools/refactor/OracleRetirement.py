import argparse
import json
from pathlib import Path
import re
import subprocess
import sys


ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / 'rewrite/m12/oracle-inventory.tsv'
REVIEW = ROOT / 'rewrite/m12/oracle-coverage.json'


def resource(path):
    return ('/test/resources/oracle/' in path or '/test/resources/traffic/' in path
            or '/test/resources/contract/' in path or path.startswith('oracle/')
            or path.endswith('/test/resources/settings.json')
            or '/test/resources/master-' in path)


def inventory(files, read):
    sources = {path: read(path) for path in files if '/test/' in path and path.endswith('.scala')}
    references = {path: set(re.findall(r'\b[A-Za-z_][A-Za-z0-9_]*\b', content))
                  for path, content in sources.items()}
    readers = {path for path, content in sources.items()
               if re.search(r'oracle/|traffic/|contract/|settings\.json|master-4bb|getResource', content)
               or re.search(r'Oracle|Replay|Traffic|Recorded', Path(path).stem)}
    while True:
        names = {Path(path).stem for path in readers}
        expanded = readers | {path for path, names_used in references.items() if names & names_used}
        if expanded == readers:
            break
        readers = expanded
    result = {path: 'oracle-file' for path in files if resource(path)}
    result.update({path: 'resource-review' for path in files
                   if '/test/resources/' in path and path not in result})
    for path in readers:
        named = re.search(r'Oracle|Replay|Traffic|Recorded', Path(path).stem)
        if Path(path).stem.endswith('Suite'):
            result[path] = 'replay-suite' if named else 'suite-review'
        else:
            result[path] = 'replay-support' if named else 'reader-support'
    for path in files:
        if path.startswith(('scripts/dev/', 'modules/web/test/')) and (
                re.search(r'oracle|capture|replay', path, re.IGNORECASE)
                or path.endswith('.patch')):
            result[path] = 'capture-tool'
    return result


def render(entries, reviews, files, read):
    unknown = reviews.keys() - entries.keys()
    if unknown:
        raise ValueError('coverage refers to missing inventory entries: ' + ', '.join(sorted(unknown)))
    rows = ['path\tkind\tlasting_test\tlaw']
    for path, kind in sorted(entries.items()):
        review = reviews.get(path)
        if review:
            test, law = review['test'], review['law']
            if test not in files or resource(test) or not law or law not in read(test):
                raise ValueError('coverage must name an existing test and its exact case: ' + path)
            if re.search(r'Oracle|Replay|Traffic|Recorded', Path(test).stem):
                raise ValueError('a replay cannot replace a replay: ' + path)
            if any('\t' in value or '\n' in value for value in (test, law)):
                raise ValueError('coverage must fit a TSV row')
        else:
            test, law = 'needs a law', 'not certified; audit the cases before removal'
        rows.append('\t'.join((path, kind, test, law)))
    return '\n'.join(rows) + '\n'


def main():
    parser = argparse.ArgumentParser(description='Inventory master-answer retirement without reading answer bytes')
    parser.add_argument('--write', action='store_true')
    args = parser.parse_args()
    files = set(subprocess.check_output(['git', 'ls-files'], cwd=ROOT, text=True).splitlines())
    read = lambda path: (ROOT / path).read_text()
    entries = inventory(files, read)
    result = render(entries, json.loads(REVIEW.read_text()), files, read)
    if args.write:
        OUTPUT.write_text(result)
    elif not OUTPUT.exists() or OUTPUT.read_text() != result:
        print('oracle inventory is stale; run python3 tools/refactor/OracleRetirement.py --write', file=sys.stderr)
        return 1
    print(str(len(entries)) + ' inventory entries; ' + str(result.count('\tneeds a law\t')) + ' need coverage review')
    return 0


if __name__ == '__main__':
    sys.exit(main())
