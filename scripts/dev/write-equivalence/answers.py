import collections
import json
import sys

volatile = {"updatedAt", "createdAt", "uid", "origin", "creator", "formatting", "illustration"}


def parsed(text):
    try:
        return json.loads(text)
    except ValueError:
        return text


def paths(left, right, at=""):
    if isinstance(left, dict) and isinstance(right, dict):
        found = []
        for key in sorted(set(left) | set(right)):
            if key in volatile:
                continue
            if key not in left or key not in right:
                found.append(f"{at}.{key} ({'next only' if key not in left else 'master only'})")
            else:
                found += paths(left[key], right[key], f"{at}.{key}")
        return found
    if isinstance(left, list) and isinstance(right, list):
        if len(left) != len(right):
            return [f"{at}[] length {len(left)} vs {len(right)}"]
        found = []
        for one, other in zip(left, right):
            found += paths(one, other, f"{at}[]")
        return found
    return [] if left == right else [at or "(text)"]


master = [json.loads(line) for line in open(sys.argv[1], encoding="utf-8")]
mine = [json.loads(line) for line in open(sys.argv[2], encoding="utf-8")]
assert [row["name"] for row in master] == [row["name"] for row in mine], "different steps"
statuses = collections.Counter()
differences = collections.Counter()
examples = {}
for theirs, ours in zip(master, mine):
    group = " ".join(theirs["name"].split(" ")[:2])
    if theirs["status"] != ours["status"]:
        statuses[(group, theirs["status"], ours["status"])] += 1
        continue
    if theirs["status"] >= 400:
        differences[(group, "refusal body")] += 1
        continue
    for path in paths(parsed(theirs["body"]), parsed(ours["body"])):
        differences[(group, path)] += 1
        examples.setdefault((group, path), theirs["name"])
print("status differences:")
for key, count in sorted(statuses.items()):
    print(" ", key, count)
print("body differences (same status):")
for key, count in sorted(differences.items()):
    print(" ", key, count, "e.g.", examples.get(key, ""))
