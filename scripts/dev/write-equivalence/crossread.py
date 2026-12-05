import collections
import json
import sys
import urllib.error
import urllib.request

base = sys.argv[1]


def get(path):
    try:
        with urllib.request.urlopen(base + path, timeout=300) as answer:
            return answer.status, answer.read().decode("utf-8")
    except urllib.error.HTTPError as refused:
        return refused.code, refused.read().decode("utf-8")


statuses = collections.Counter()
failures = []
status, text = get("/api/citekeys")
citekeys = json.loads(text)
for path in ["/api/source-aliases", "/api/contradictions"]:
    status, _ = get(path)
    statuses[(path, status)] += 1
for citekey in citekeys:
    for path in [f"/api/sources/{citekey}?body=false", f"/api/sources/{citekey}/view", f"/api/neighbors/{citekey}",
                 f"/api/sources/{citekey}/export"]:
        status, body = get(path)
        statuses[(path.split("/")[-1].split("?")[0] if "/view" in path or "/export" in path else path.split("/")[2], status)] += 1
        if status != 200:
            failures.append((path, status, body[:200]))
print(len(citekeys), "citekeys")
for key, count in sorted(statuses.items()):
    print(key, count)
for failure in failures[:20]:
    print(failure)
