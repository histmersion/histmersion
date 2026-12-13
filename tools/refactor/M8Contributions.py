import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess


SOURCE = "modules/server/src/test/resources/oracle/registries/data.txt"
FIXES = {
    "unresolved-short-citekeys": (10, "EveryFix"),
    "stale-chunks": (20, "EveryFix"),
    "finding-geocode": (30, "WhenNamed"),
    "finding-unplaced": (40, "WhenNamed"),
    "place-kind": (50, "WhenNamed"),
    "place-grid-point": (60, "WhenNamed"),
    "place-imported-point-area": (70, "WhenNamed"),
    "article-critique-pairing": (80, "WhenNamed"),
}
FIGURES = {
    "library": ("sources", "findings"),
    "research": ("articles",),
    "catalogue": ("events", "places", "periods", "presets"),
}
STORES = {
    "AgentHomes": ("agents", "agent definitions", "install"),
    "CodexSessions": ("codex-home", "Codex home of the agent runs (transcripts, state)", "other"),
    "IngestOriginals": ("originals", "stored originals (uploads)", "corpus"),
    "Spool": ("acquire-spool", "acquisition scratch", "corpus"),
    "CorpusFolder": ("corpus", "corpus folder (seed)", "corpus"),
    "Backups": ("backups", "backups", "backups"),
    "Bundles": ("bundles", "bundle scratch", "corpus"),
    "DatabaseCluster": ("database-cluster", "database files (bundled Postgres)", "database"),
}


def quoted(value):
    return json.dumps(value, ensure_ascii=False)


def vector(values):
    return "Vector(" + ", ".join(values) + ")" if values else "Vector.empty"


def parse(text):
    owners = []
    reports = []
    for line in text.splitlines():
        if line.startswith("owner "):
            owners.append((line[6:], []))
        elif line.startswith("  "):
            owners[-1][1].append(line.strip().split("\t"))
        elif line.startswith("lint report\t"):
            reports = line.split("\t")[1].split(",")
    return owners, reports


def location(owner):
    name = owner.removeprefix("util.").title().replace(".", "") + "Protocol"
    if owner in ("util.jobs", "util.identity", "util.log", "util.database"):
        package = "server.data"
        part = "modules/server"
    elif owner == "util.data":
        package = "util.data.registry"
        part = "modules/util/data/model"
    else:
        package = f"domain.{owner}.data"
        part = f"modules/{owner}/model"
    return name, package, f"{part}/src/main/scala/com/histmersion/{package.replace('.', '/')}/{name}.scala"


def render(owner, rows, reports):
    name, package, path = location(owner)
    imports = {"util.data.registry.{Contribution, OwnedTable}", "util.database.Schema"}
    fields = [f"owner = Contribution.Owner({quoted(owner)})"]
    stores = []
    tables = []
    carried = []
    merges = []
    mirrors = []
    caches = []
    tasks = []
    checks = []
    guarded = []
    catalogue = owner == "catalogue"
    for row in rows:
        kind, *values = row
        if kind == "tables":
            tables = [f"OwnedTable(Schema.Table({quoted(table)}))" for table in values[0].split(",")]
        elif kind == "stores":
            for store in values[0].split(",") if values else ():
                if catalogue:
                    continue
                imports.add("util.storage.Location")
                key, label, group = STORES[store]
                stores.append(
                    f"Contribution.Store(Location.{store}, Contribution.Store.Name({quoted(key)}), "
                    f"Contribution.Store.Label({quoted(label)}), Contribution.Store.Group({quoted(group)}), "
                    "None, Vector.empty, Vector.empty)"
                )
        elif kind == "backup":
            if values != ["stores= guarded="]:
                if values != ["stores= guarded=sources:source"]:
                    raise ValueError(f"unknown backup: {row}")
                imports.update(("util.data.backup.Backup", "util.data.diagnostics.Figure"))
                guarded = ['Backup.Share.Guarded(Schema.Table("sources"), Figure.Noun("source"))']
        elif kind == "carried":
            imports.add("util.data.exchange.Entry")
            entry, record, table, steps = values
            record = record.removeprefix("record=")
            if record != "-":
                imports.add("util.data.exchange.Kind")
            table = table.removeprefix("table=")
            steps = steps.removeprefix("steps=")
            dispatched = []
            for step in steps.split(","):
                stage, rank = step.split("@")
                dispatched.append(f"Entry.Step(Entry.Stage.{stage}, Entry.Rank({int(rank)}))")
            blobs = {"Source": ["Body", "Original"], "Asset": ["Asset"]}.get(record, [])
            carried.append(
                f"Entry(Entry.Name({quoted(entry)}), "
                + ("None" if record == "-" else f"Some(Kind.{record})") + ", "
                + ("None" if table == "-" else f"Some(Schema.Table({quoted(table)}))") + ", "
                + vector(dispatched) + ", " + vector([f"Entry.Blob.{blob}" for blob in blobs]) + ")"
            )
        elif kind == "merge":
            imports.update(("util.data.exchange.Kind", "util.data.exchange.MergeRule"))
            record, label, referable, planning = values
            label = label.removeprefix("label=")
            if label == "-":
                selected = "None"
            else:
                match = re.fullmatch(r"SELECT (\w+) FROM (\w+) WHERE uid = l.local_uid", label)
                if match:
                    column, table = match.groups()
                    selected = f"Some(MergeRule.Label(Schema.Table({quoted(table)}), Schema.Column({quoted(column)})))"
                elif label == "SELECT left(text, 60) FROM queue_items WHERE uid = l.local_uid":
                    selected = ('Some(MergeRule.Label(Schema.Table("queue_items"), Schema.Column("text"), '
                                'MergeRule.Projection.Prefix(MergeRule.Length(60))))')
                else:
                    raise ValueError(f"unknown label: {label}")
            merges.append(
                f"MergeRule(Kind.{record}, {selected}, MergeRule.Referable."
                + ("Yes" if referable == "referable=true" else "No") + ", MergeRule.Planning."
                + ("Active" if planning == "planning=true" else "Inactive") + ")"
            )
        elif kind == "mirror":
            imports.add("util.data.mirror.Export")
            record, placement = values
            target = ('Export.Placement.InDirectory(Export.Directory("sources"))'
                      if placement == "InDirectory(sources)" else "Export.Placement.ByType")
            mirrors.append(f"Export(Export.Name({quoted(record)}), {target})")
        elif kind == "cache":
            cache, label, holding, stale = values
            if catalogue and holding.startswith("InStore("):
                continue
            imports.add("util.data.maintenance.CacheSpec")
            if holding == "InMemory":
                target = "CacheSpec.Holding.InMemory"
            else:
                match = re.fullmatch(r"InTables\(List\((.*)\)\)", holding)
                if not match:
                    raise ValueError(f"unknown holding: {holding}")
                target = "CacheSpec.Holding.InTables(" + vector([
                    f"Schema.Table({quoted(table)})" for table in match[1].split(", ")
                ]) + ")"
            events = [f"CacheSpec.Event.{event}" for event in stale.removeprefix("stale=").split(",") if event]
            caches.append(f"CacheSpec(Contribution.Cache.Name({quoted(cache)}), Contribution.Cache.Label({quoted(label)}), {target}, {vector(events)})")
        elif kind == "task":
            imports.add("util.data.maintenance.Task")
            tasks.append(f"Task(Task.Name({quoted(values[0])}))")
        elif kind == "check":
            imports.add("util.data.checks.Rule")
            check, fixing = values
            if fixing == "fix=true":
                rank, selection = FIXES[check]
                fix = f"Some(Rule.Fix(Rule.Rank({rank}), Rule.Selection.{selection}))"
            else:
                fix = "None"
            checks.append(f"Rule(Rule.Name({quoted(check)}), {fix}, Rule.Order({reports.index(check)}))")
        else:
            raise ValueError(f"unknown registry row: {row}")
    if catalogue:
        fields.append("stores = CatalogueData.contribution.stores")
    else:
        fields.append("stores = " + vector(stores))
    fields.append("tables = " + vector(tables))
    if guarded:
        fields.append("backup = Backup.Share(\n      Vector.empty,\n      " + vector(guarded) + ",\n      Vector.empty\n    )")
    if owner == "util.log":
        imports.add("util.data.backup.Backup")
        fields.append("backup = Backup.Share(Vector.empty, Vector.empty, " + vector([
            f"Schema.Table({quoted(table)})" for table in ("log_events", "log_writes", "log_counts")
        ]) + ")")
    for field, values in (("carried", carried), ("mergeRules", merges), ("mirror", mirrors),
                          ("caches", caches), ("tasks", tasks), ("checks", checks)):
        if values:
            fields.append(field + " = " + vector(values))
    figures = FIGURES.get(owner, ())
    if figures or owner == "util.jobs":
        imports.add("util.data.diagnostics.Figure")
        if figures:
            fields.append("figures = " + vector([f"Figure.Noun({quoted(noun)})" for noun in figures]))
        if owner == "util.jobs":
            fields.append("figuresScope = Figure.Scope.Jobs")
    text = "package com.histmersion\npackage " + package + "\n\n"
    text += "\n".join("import " + item for item in sorted(imports)) + "\n\n"
    text += f"object {name}:\n  def contribution: Contribution = Contribution(\n    "
    text += ",\n    ".join(fields) + "\n  )\n"
    return path, text


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    raw = (args.root / SOURCE).read_bytes()
    pinned = subprocess.check_output(["git", "show", "4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21:" + SOURCE])
    if hashlib.sha256(raw).digest() != hashlib.sha256(pinned).digest():
        raise ValueError("registry answer differs from pinned master")
    owners, reports = parse(raw.decode())
    for owner, rows in owners:
        path, text = render(owner, rows, reports)
        target = args.root / path
        if args.check:
            formatted = subprocess.check_output(["scalafmt", "--stdin", "--stdout", "--assume-filename", path], input=text.encode())
            if target.read_bytes() != formatted:
                raise ValueError(f"generated contribution differs: {path}")
        else:
            if target.exists():
                raise ValueError(f"refusing to replace: {path}")
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text)
            subprocess.run(["scalafmt", "--non-interactive", str(target)], check=True)
        print(path)


if __name__ == "__main__":
    main()
