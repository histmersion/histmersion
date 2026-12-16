import argparse
from decimal import Decimal
import hashlib
import json
from pathlib import Path
import re
import subprocess


ROOT = Path(__file__).resolve().parents[2]
PIN = "411ba5c21f77bb722d9e4423279904fb4d9ef256"
RESOURCES = "modules/server/src/test/resources/"
OUTPUT = RESOURCES + "oracle/m9/"
PREREQUISITES = {
    "S1": ["S0"], "S2": ["S1"], "S3": ["S2"], "S4": ["S3"],
    "S5": ["S4"], "S6": ["S4", "S5"],
    "S7": [f"S{index}" for index in range(1, 7)], "S8": ["S7"],
    "S9": ["S8"], "S10": ["S9"], "S11": ["S9", "S10"],
    "S12": ["S11"], "S13": ["S12"], "S14": ["S3", "S5", "S7"],
    "S15": [f"S{index}" for index in range(15)],
}
FRESH_TESTS = (
    ("domain/automation/agents/AgentEngineSuite.scala", "S9", "S7",
     "watchdog: a step that comes back from a stalled run is not checkpointed; the resumed run does it again"),
    ("server/agents/AcquireRecheckDbSuite.scala", "S13", "S2",
     "the research state: each acquisition's verdict and who acts, its history, each task's actor"),
    ("server/agents/PlanRefreshRunSuite.scala", "S12", "S6",
     "the views of the plan pools write nothing: agent quota, agent models and the scheduler, read-only"),
)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def git(*arguments):
    return subprocess.check_output(["git", "-C", str(ROOT), *arguments])


def encoded(value):
    def render(item):
        if isinstance(item, Decimal):
            if not item.is_finite():
                raise ValueError("capture JSON must contain finite decimal values")
            return str(item)
        if isinstance(item, dict):
            return "{" + ",".join(json.dumps(key, ensure_ascii=False) + ":" + render(value)
                                   for key, value in sorted(item.items())) + "}"
        if isinstance(item, (list, tuple)):
            return "[" + ",".join(map(render, item)) + "]"
        return json.dumps(item, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    try:
        text = json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False, sort_keys=True)
    except TypeError:
        text = render(value)
    result = (text + "\n").encode()
    if re.search(rb"hmrt_[0-9a-fA-F]+", result):
        raise ValueError("refusing to write an unredacted capture run token")
    return result


def dependencies(owner):
    result = set(PREREQUISITES.get(owner, []))
    for prerequisite in tuple(result):
        result.update(dependencies(prerequisite))
    return sorted(result, key=lambda slice: int(slice[1:]))


def transcript_blocks(data):
    lines = data.decode().splitlines(keepends=True)
    starts = [index for index, line in enumerate(lines) if line.startswith("=== ")]
    if not starts or starts[0] != 0:
        raise ValueError("a transcript must start with an exact test heading")
    blocks = [(lines[start].removeprefix("=== ").rstrip("\n"), start + 1,
               "".join(lines[start:end]).encode())
              for start, end in zip(starts, starts[1:] + [len(lines)])]
    if len({name for name, _, _ in blocks}) != len(blocks):
        raise ValueError("duplicate transcript test heading")
    return blocks


def ownership(document):
    owners = {}
    answer = None
    for line in document.splitlines():
        if match := re.fullmatch(r"#### `oracle/(automation/runs/[^`]+)` \(\d+\)", line):
            answer = match[1]
        elif line.startswith("### "):
            answer = None
        elif answer and (match := re.fullmatch(r"\| (.+) \| (S\d+) \| notYet \|", line)):
            key = (answer, match[1])
            if key in owners:
                raise ValueError(f"duplicate ownership: {key}")
            owners[key] = match[2]
    return owners


def supporting_owner(answer, label):
    if answer == "automation/agent-trees.txt" or answer == "contract/toolbox.json":
        return "S3"
    if label.startswith("workflow"):
        name = label.split()[1]
        if name in {"review-article", "compile-article", "infer-filter", "propose-articles"}:
            return "S10"
        return "S11" if name == "hint-effect" else "S9"
    if label.startswith("manager kind"):
        return "S11"
    if label.startswith(("objectives", "approval subject kinds")):
        return "S10"
    return "S3"


def supporting_blocks(answer, data):
    if answer in {"automation/agent-trees.txt", "contract/toolbox.json"}:
        return [("<document>", 1, data)]
    lines = data.decode().splitlines(keepends=True)
    starts = [index for index, line in enumerate(lines) if line.strip() and not line.startswith(" ")]
    return [(lines[start].rstrip("\n"), start + 1, "".join(lines[start:end]).encode())
            for start, end in zip(starts, starts[1:] + [len(lines)])]


def generated():
    owners = ownership((ROOT / "rewrite/m9/acceptance.md").read_text())
    if len(owners) != 191:
        raise ValueError(f"expected 191 exact ownership rows, found {len(owners)}")
    paths = git("ls-tree", "-r", "--name-only", PIN, RESOURCES + "oracle/automation").decode().splitlines()
    paths += [RESOURCES + "oracle/registries/engine.txt", RESOURCES + "contract/toolbox.json"]
    if len(paths) != 21:
        raise ValueError("master automation answer inventory changed")
    decision = ROOT / OUTPUT / "reference-decision.json"
    refreshed = decision.is_file()
    reference_hashes = {}
    if refreshed:
        selected = json.loads(decision.read_text())
        if selected["master"] != PIN or selected["owner"] != "current master is the reference for M9":
            raise ValueError("M9 reference decision does not select the pinned current master")
        reference_hashes = {entry["path"]: entry["sha256"] for entry in selected["answers"]}
    fresh_owners = {(f"automation/runs/{Path(source).stem}.txt", name): owner
                    for source, owner, _, name in FRESH_TESTS}
    contents, answers, ledger = {}, [], []
    observed = set()
    for source in sorted(paths):
        answer = source.removeprefix(RESOURCES).removeprefix("oracle/")
        destination = RESOURCES + "oracle/m9/frozen/" + answer
        data = (ROOT / destination).read_bytes() if refreshed else git("show", f"{PIN}:{source}")
        if re.search(rb"hmrt_[0-9a-fA-F]+", data):
            raise ValueError("refusing to write an unredacted capture run token")
        if refreshed and reference_hashes.get(answer) != sha256(data):
            raise ValueError(f"owner-selected current-master answer differs: {answer}")
        contents[destination] = data
        answers.append(dict(answer=answer, source=source, resource=destination.removeprefix(RESOURCES + "oracle/"),
                            sha256=sha256(data), lines=len(data.splitlines())))
        is_run = answer.startswith("automation/runs/")
        blocks = transcript_blocks(data) if is_run else supporting_blocks(answer, data)
        for label, line, block in blocks:
            if is_run:
                key = (answer, label)
                owner = (owners | fresh_owners)[key]
                observed.add(key)
                suite = Path(answer).stem
            else:
                owner = supporting_owner(answer, label)
                suite = ("ContractSnapshotSuite" if answer.startswith("contract/") else
                         "RegistrySnapshotSuite" if answer.startswith("registries/") else "AutomationOracleSuite")
            ledger.append(dict(answer=answer, test=label, line=line, sha256=sha256(block), owner=owner,
                               prerequisites=dependencies(owner), suite=suite, state="notYet",
                               requests=[], artifacts=[sha256(data)], capture="notRun"))
    if observed != set(owners) | (set(fresh_owners) if refreshed else set()):
        raise ValueError("ownership does not equal master's exact test names")
    if refreshed and set(reference_hashes) != {entry["answer"] for entry in answers}:
        raise ValueError("owner-selected answer inventory differs")
    contents[OUTPUT + "answers.json"] = encoded(dict(master=PIN, answers=answers))
    contents[OUTPUT + "ledger.jsonl"] = b"".join(encoded(row) for row in ledger)
    fresh = []
    for relative, owner, contribution, name in FRESH_TESTS:
        source = "modules/server/src/test/scala/com/histmersion/" + relative
        data = git("show", f"{PIN}:{source}")
        if data.decode().count(f'test("{name}"):') != 1:
            raise ValueError(f"fresh current-master case is not uniquely registered: {name}")
        suite = Path(source).stem
        if (f"automation/runs/{suite}.txt", name) in owners:
            raise ValueError("a fresh-only case already has a frozen answer")
        fresh.append(dict(suite=suite, test=name, source=source, source_sha256=sha256(data), owner=owner,
                          contribution=contribution, prerequisites=dependencies(owner), state="notYet",
                          capture="recorded" if refreshed else "notRun",
                          reference="current master" if refreshed else "absent",
                          decision="Owner 2026-12-16: current master is the M9 reference" if refreshed else "Q4 pending"))
    contents[OUTPUT + "fresh-tests.json"] = encoded(dict(master=PIN, tests=fresh))
    resources = git("ls-tree", "-r", "--name-only", PIN, "agents", "skills", "plugin", "docs/writing-guide.md").decode().splitlines()
    contents[OUTPUT + "definition-inputs.json"] = encoded(dict(master=PIN, files=[
        dict(path=name, sha256=sha256(git("show", f"{PIN}:{name}"))) for name in resources
    ]))
    return contents, answers, ledger


def run(check):
    contents, answers, ledger = generated()
    for name, data in contents.items():
        path = ROOT / name
        if check:
            if not path.is_file() or path.read_bytes() != data:
                raise ValueError(f"immutable answer or ledger differs: {name}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            if path.exists() and "/frozen/" in name and path.read_bytes() != data:
                raise ValueError(f"refusing to overwrite a frozen answer: {name}")
            path.write_bytes(data)
    runs = sum(row["answer"].startswith("automation/runs/") for row in ledger)
    print(f"M9: {len(answers)} answers, {len(ledger)} uniquely owned sections, {runs} exact run blocks")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    run(parser.parse_args().check)
