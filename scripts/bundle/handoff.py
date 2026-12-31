import argparse
import hashlib
import json
import os
from pathlib import Path
import plistlib
import pwd
import re
import shutil
import subprocess
import sys
import time
import urllib.parse
import zipfile


HERE = Path(__file__).resolve().parent
CHECKOUT = HERE.parent.parent
SECRET_PREFIX = "HISTMERSION_PLUGIN_SECRET_"
SECRET_VARIABLES = "histmersion.plugin-host.secret-variables"
OA_INDEX = "oa-index"
OA_SUCCESSORS = ["oa-unpaywall", "oa-core", "oa-openalex", "oa-landing"]
PLUGINS_PATH = ["histmersion", "plugins"]
BACKUP_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,122}\.dump")
REFERENCE = re.compile(r"""(["'])env:([A-Za-z_][A-Za-z0-9_]*)\1""")
DECLARED = re.compile(r"\$\{\?([A-Za-z_][A-Za-z0-9_]*)\}")
OPENING = re.compile(r"""^\s*((?:"[^"]*"|[A-Za-z0-9_-]+)(?:\.(?:"[^"]*"|[A-Za-z0-9_-]+))*)\s*[=:]?\s*\{\s*$""")
ASSIGNMENT = re.compile(r"""^\s*((?:"[^"]*"|[A-Za-z0-9_-]+)(?:\.(?:"[^"]*"|[A-Za-z0-9_-]+))*)\s*[=:]\s*(.*?)\s*$""")
CLOSING = re.compile(r"^\s*\}\s*$")
QUOTED = re.compile(r'"([^"]*)"')
LOOPBACK_NAMES = {"localhost", "127.0.0.1", "::1"}
LOOPBACK_NETWORKS = {"127.0.0.0/8", "::1/128"}
UNAPPROVED = re.compile(r"^Unapproved\([a-z][a-z0-9-]*,([0-9a-f]{64})\)$")


class Refused(Exception):
    pass


def code_part(line):
    quote = None
    index = 0
    while index < len(line):
        character = line[index]
        if quote:
            if character == "\\":
                index += 2
                continue
            if character == quote:
                quote = None
        elif character in "\"'":
            quote = character
        elif character == "#" or line.startswith("//", index):
            return line[:index]
        index += 1
    return line


def segments(path):
    return [part.strip('"') for part in re.findall(r'"[^"]*"|[^.]+', path)]


def structure(text):
    depth = []
    stack = []
    rows = []
    for number, line in enumerate(text.splitlines()):
        code = code_part(line)
        opened = OPENING.match(code)
        if opened:
            parts = segments(opened.group(1))
            stack = stack + parts
            depth.append(len(parts))
            rows.append({"kind": "open", "line": number, "path": list(stack)})
            continue
        if CLOSING.match(code):
            rows.append({"kind": "close", "line": number, "path": list(stack)})
            if depth:
                stack = stack[: len(stack) - depth.pop()]
            continue
        assigned = ASSIGNMENT.match(code)
        if assigned and not assigned.group(2).rstrip().endswith("{"):
            rows.append({"kind": "set", "line": number, "path": stack + segments(assigned.group(1)),
                         "value": assigned.group(2)})
        elif code.strip():
            rows.append({"kind": "other", "line": number, "path": list(stack), "text": code.strip()})
    return rows


def declared_variables(texts):
    found = set()
    for text in texts:
        found.update(DECLARED.findall(text))
    return found


def top_level_keys(text):
    return sorted({row["path"][0] for row in structure(text) if row["kind"] in ("set", "open") and row["path"]})


def declares(reference_texts, path):
    for text in reference_texts:
        for row in structure(text):
            if row["path"] == path:
                return True
    return False


def secret_name(name):
    if name.startswith(SECRET_PREFIX):
        return name
    stem = name[len("HISTMERSION_"):] if name.startswith("HISTMERSION_") else name
    return SECRET_PREFIX + stem.upper()


def secret_references(text):
    found = []
    for number, line in enumerate(text.splitlines()):
        for match in REFERENCE.finditer(code_part(line)):
            found.append((number + 1, match.group(2)))
    return found


def rewrite_secrets(text, mode, listed_allowed):
    renames = {}
    listed = []
    for _, name in secret_references(text):
        if name.startswith(SECRET_PREFIX):
            continue
        if mode == "list":
            if not listed_allowed:
                raise Refused(f"{SECRET_VARIABLES} is not a setting of this candidate; rename the variables instead")
            if name not in listed:
                listed.append(name)
        else:
            renames[name] = secret_name(name)
    if len(set(renames.values())) != len(renames):
        raise Refused("two variables would get the same plugin secret name: " + ", ".join(sorted(renames)))

    def renamed(line):
        code = code_part(line)
        rest = line[len(code):]
        quoted = REFERENCE.sub(lambda m: f"{m.group(1)}env:{renames.get(m.group(2), m.group(2))}{m.group(1)}", code)
        return quoted + rest

    rewritten = "\n".join(renamed(line) for line in text.splitlines()) + ("\n" if text.endswith("\n") else "")
    if listed:
        rewritten += f"{SECRET_VARIABLES} = [{', '.join(json.dumps(name) for name in listed)}]\n"
    return rewritten, renames, listed


def successor_keys(defaults):
    return {plugin: set(top_level_keys(defaults.get(plugin, ""))) for plugin in OA_SUCCESSORS}


def rewrite_oa_index(text, keys):
    rows = structure(text)
    lines = text.splitlines()
    legacy = PLUGINS_PATH + [OA_INDEX]
    order = PLUGINS_PATH + ["order"]
    removed = set()
    carried = []
    notes = []
    already = {tuple(row["path"]) for row in rows if row["kind"] == "set"}
    for row in rows:
        path = row["path"]
        if row["kind"] == "set" and path[: len(legacy)] == legacy and len(path) > len(legacy):
            key = path[len(legacy):]
            targets = [plugin for plugin in OA_SUCCESSORS if key[0] in keys.get(plugin, set())]
            if not targets:
                notes.append(f"line {row['line'] + 1}: {'.'.join(path)} — none of {', '.join(OA_SUCCESSORS)} has "
                             f"'{key[0]}'; left in place, the candidate ignores it")
                continue
            removed.add(row["line"])
            for plugin in targets:
                target = PLUGINS_PATH + [plugin] + key
                if tuple(target) in already:
                    notes.append(f"line {row['line'] + 1}: {'.'.join(target)} is set already; kept as written")
                    continue
                already.add(tuple(target))
                carried.append((target, row["value"]))
            notes.append(f"line {row['line'] + 1}: {'.'.join(path)} carried to {', '.join(targets)}")
        elif row["kind"] == "set" and path == order and OA_INDEX in row["value"]:
            listed = [item.strip().strip('"') for item in row["value"].strip("[]").split(",") if item.strip()]
            replaced = []
            for item in listed:
                for chosen in (OA_SUCCESSORS if item == OA_INDEX else [item]):
                    if chosen not in replaced and (item != OA_INDEX or chosen not in listed):
                        replaced.append(chosen)
            line = lines[row["line"]]
            code = code_part(line)
            prefix = code[: code.index("[")]
            lines[row["line"]] = prefix + "[" + ", ".join(replaced) + "]" + line[len(code):]
            notes.append(f"line {row['line'] + 1}: {OA_INDEX} in plugins.order replaced by its successors")
        elif row["kind"] == "other" and OA_INDEX in row["text"]:
            notes.append(f"line {row['line'] + 1}: '{row['text']}' names {OA_INDEX} in a form this tool does not "
                         "rewrite; edit it by hand")
    for row in rows:
        if row["kind"] == "open" and row["path"] == legacy:
            closing = next((other["line"] for other in rows if other["kind"] == "close"
                            and other["line"] > row["line"] and other["path"] == legacy), None)
            inside = [other for other in rows if row["line"] < other["line"] < (closing or row["line"])
                      and other["kind"] != "close"]
            if closing is not None and all(other["line"] in removed for other in inside):
                removed.update({row["line"], closing})
    kept = [line for number, line in enumerate(lines) if number not in removed]
    rewritten = "\n".join(kept) + "\n"
    if carried:
        rewritten += "".join(f"{'.'.join(path)} = {value}\n" for path, value in carried)
    return rewritten, notes


def environment_plan(environment, declared, renames, legacy_enabled):
    planned = dict(environment)
    notes = []
    noted = set()
    for old, new in sorted(renames.items()):
        if old not in environment:
            notes.append(f"{old}: named by a plugin secret reference, but the service does not set it")
        elif old in declared:
            planned[new] = environment[old]
            notes.append(f"{new}: set from {old}, which stays: the candidate's settings read it too")
        else:
            planned[new] = planned.pop(old)
            notes.append(f"{new}: moved from {old}, which nothing else reads")
        noted.add(old)
    old_enabled = "HISTMERSION_PLUGIN_OA_INDEX_ENABLED"
    if old_enabled in environment:
        carried = []
        for plugin in legacy_enabled:
            name = "HISTMERSION_PLUGIN_" + plugin.upper().replace("-", "_") + "_ENABLED"
            if name not in planned:
                planned[name] = environment[old_enabled]
                carried.append(name)
        notes.append(f"{old_enabled}: the candidate ignores it; its value carried to {', '.join(carried) or 'nothing'}")
        noted.add(old_enabled)
    for name in sorted(planned):
        if (name.startswith("HISTMERSION_") and name not in declared and not name.startswith(SECRET_PREFIX)
                and name not in noted):
            notes.append(f"{name}: no setting of the candidate reads it; kept, without effect")
    return planned, notes


def last_setting(text, rows, path):
    found = None
    for row in rows:
        if row["kind"] == "set" and row["path"] == path and not row["value"].strip().startswith("${?"):
            found = row
    if found is None:
        return None
    value = found["value"]
    if value.lstrip().startswith("[") and "]" not in value:
        for line in text.splitlines()[found["line"] + 1:]:
            value += " " + code_part(line)
            if "]" in line:
                break
    return value


def quoted(value):
    return QUOTED.findall(value or "")


def access_plan(text, environment):
    rows = structure(text)
    public = environment.get("HISTMERSION_PUBLIC_URL") or next(
        iter(quoted(last_setting(text, rows, ["histmersion", "server", "public-url"]))), None)
    hosts = quoted(last_setting(text, rows, ["histmersion", "auth", "hosts"]))
    origins = quoted(last_setting(text, rows, ["histmersion", "auth", "origins"]))
    trusted = quoted(last_setting(text, rows, ["histmersion", "auth", "trusted-networks"]))
    lines, notes, flags = [], [], []
    url = urllib.parse.urlsplit(public) if public else None
    names = list(hosts)
    if url and url.hostname and url.hostname not in LOOPBACK_NAMES and url.hostname not in names:
        names.append(url.hostname)
        lines.append(f'histmersion.auth.hosts += "{url.hostname}"')
        notes.append(f"auth.hosts: {url.hostname} added, the host of public-url (master admitted it by itself, "
                     "next only by this list)")
    if url and url.scheme in ("http", "https"):
        port = f":{url.port}" if url.port and url.port != {"http": 80, "https": 443}[url.scheme] else ""
        for name in names:
            origin = f"{url.scheme}://{name}{port}"
            if origin not in origins:
                lines.append(f'histmersion.auth.origins += "{origin}"')
                notes.append(f"auth.origins: {origin} added, so the page served there may send changes (master "
                             "admitted public-url's origin by itself, next only by this list)")
    beyond = [network for network in trusted if network not in LOOPBACK_NETWORKS]
    if beyond:
        flags.append("auth.trusted-networks lists " + ", ".join(beyond) + ": master let requests from these act "
                     "as the owner without the key; next admits them only as anonymous (the public operations), "
                     "and the key or a session it opened is needed for everything else. Nothing is let in more "
                     "than before; to have them need the key for the public operations too, move them to "
                     "auth.authenticated-networks")
    return {"public-url": public, "hosts": names, "lines": lines, "notes": notes, "flags": flags}


def kit_resources(kit):
    references = []
    defaults = {}
    lib = kit / "lib"
    for jar in sorted(lib.glob("*.jar")):
        with zipfile.ZipFile(jar) as archive:
            for entry in archive.namelist():
                if entry == "reference.conf":
                    references.append(archive.read(entry).decode())
                elif entry.startswith("META-INF/histmersion/plugins/") and entry.endswith(".conf"):
                    defaults[entry.rsplit("/", 1)[1][: -len(".conf")]] = archive.read(entry).decode()
    if not references:
        raise Refused(f"no reference.conf in {lib}: not a relink kit")
    return references, defaults


def read_environment(path):
    if path is None:
        return {}, None
    if path.suffix == ".json":
        return json.loads(path.read_text()), None
    with open(path, "rb") as source:
        document = plistlib.load(source)
    return dict(document.get("EnvironmentVariables", {})), document.get("Label")


def backups_inventory(data):
    found = []
    for directory in ("backups", "bundles"):
        folder = data / directory
        if not folder.is_dir():
            continue
        for path in sorted(folder.iterdir()):
            if path.is_file():
                readable = directory != "backups" or BACKUP_NAME.fullmatch(path.name) is not None
                found.append({"area": directory, "file": path.name, "bytes": path.stat().st_size,
                              "listed by the candidate": readable})
    return found


def plugin_jars(data):
    folder = data / "plugins"
    found = []
    if folder.is_dir():
        for path in sorted(folder.glob("*.jar")):
            ids = []
            try:
                with zipfile.ZipFile(path) as archive:
                    ids = sorted(entry.rsplit("/", 1)[1][: -len(".conf")] for entry in archive.namelist()
                                 if entry.startswith("META-INF/histmersion/plugins/") and entry.endswith(".conf"))
            except zipfile.BadZipFile:
                pass
            found.append({"file": path.name, "ids": ids})
    return found


def project_coordinates(repository):
    text = (repository / "project.scala").read_text()
    name = re.search(r"//> using publish\.name (\S+)", text)
    version = re.search(r"//> using publish\.version (\S+)", text)
    if not name or not version:
        raise Refused(f"{repository}/project.scala names no publish.name and publish.version")
    return name.group(1), version.group(1)


def protected_paths(home):
    return [home / "Applications/Histmersion", home / "Library/Application Support/Histmersion",
            home / ".config/histmersion", home / "Library/LaunchAgents", home / ".local/share/histmersion",
            home / ".local/opt/histmersion", home / ".config/systemd"]


def fresh_output(out, home):
    out = out.resolve()
    for guarded in protected_paths(home):
        if out == guarded or guarded in out.parents or out in guarded.parents:
            raise Refused(f"the output {out} overlaps the live installation's {guarded}")
    if out.exists():
        raise Refused(f"the output {out} exists already")
    return out


def sha256_text(text):
    return hashlib.sha256(text.encode()).hexdigest()


def plan(config, environment_file, kit, data, repositories, out, mode, home, server_bundle=None, java_home=None):
    out = fresh_output(out, home)
    references, defaults = kit_resources(kit)
    original = config.read_text()
    listed_allowed = declares(references, SECRET_VARIABLES.split("."))
    secrets_rewritten, renames, listed = rewrite_secrets(original, mode, listed_allowed)
    rewritten, oa_notes = rewrite_oa_index(secrets_rewritten, successor_keys(defaults))
    environment, label = read_environment(environment_file)
    declared = declared_variables(references + list(defaults.values()))
    planned_environment, environment_notes = environment_plan(environment, declared, renames, OA_SUCCESSORS)
    rebuilt = []
    for repository in repositories:
        name, version = project_coordinates(repository)
        head = subprocess.run(["git", "-C", str(repository), "rev-parse", "HEAD"], capture_output=True, text=True)
        branch = subprocess.run(["git", "-C", str(repository), "branch", "--show-current"], capture_output=True,
                                text=True)
        rebuilt.append({"repository": str(repository), "artifact": name, "version": version,
                        "commit": head.stdout.strip(), "branch": branch.stdout.strip()})
    installed = plugin_jars(data) if data else []
    rebuilt_ids = {entry["artifact"].removeprefix("histmersion-plugin-") for entry in rebuilt}
    for jar in installed:
        jar["rebuilt"] = sorted(set(jar["ids"]) & rebuilt_ids) or None
    access = access_plan(rewritten, environment)
    if access["lines"]:
        rewritten = rewritten.rstrip("\n") + "\n" + "\n".join(access["lines"]) + "\n"
    out.mkdir(parents=True)
    (out / "histmersion.conf").write_text(rewritten)
    environment_out = out / "environment.json"
    environment_out.write_text(json.dumps(planned_environment, indent=2, sort_keys=True) + "\n")
    environment_out.chmod(0o600)
    record = {
        "config": {"source": str(config), "sha256": sha256_text(original), "rewritten": str(out / "histmersion.conf"),
                   "changed": rewritten != original},
        "secrets": {"rule": f"env: names start with {SECRET_PREFIX} or are listed in {SECRET_VARIABLES}",
                    "renamed": renames, "listed": listed, "list-setting-available": listed_allowed},
        "oa-index": oa_notes,
        "access": access,
        "environment": {"source": str(environment_file) if environment_file else None, "label": label,
                        "names": sorted(planned_environment), "notes": environment_notes,
                        "sha256": hashlib.sha256(environment_file.read_bytes()).hexdigest()
                        if environment_file else None},
        "kept": {"data": str(data) if data else None, "archives": backups_inventory(data) if data else []},
        "plugins": {"installed": installed, "rebuilt": rebuilt},
    }
    if server_bundle is not None:
        record["validated"] = validate(server_bundle, out, planned_environment, java_home)
    (out / "plan.json").write_text(json.dumps(record, indent=2, sort_keys=True) + "\n")
    return record


def validate(bundle, out, planned_environment, java_home):
    home = out / "validate" / "home"
    data = out / "validate" / "data"
    (home / "tmp").mkdir(parents=True)
    (data / "plugins").mkdir(parents=True)
    environment = {name: value for name, value in planned_environment.items()
                   if name.startswith("HISTMERSION_") and not name.startswith("HISTMERSION_DB_")}
    environment.update(isolated(home, {
        "HISTMERSION_CONFIG": str(out / "histmersion.conf"), "HISTMERSION_CONFIG_DIR": str(out),
        "HISTMERSION_DATA_DIR": str(data), "HISTMERSION_HOME": str(bundle), "HISTMERSION_INSTALL_DIR": str(bundle),
        "HISTMERSION_SERVICE": "none", "HISTMERSION_JVM_OPTS": f"-Xmx1g -Duser.home={home}",
        "GNUPGHOME": str(out / "validate" / "gnupg"),
    }))
    if java_home:
        environment["HISTMERSION_JAVA_HOME"] = str(java_home)
    inventory = out / "validate" / "plugins.tsv"
    answer = subprocess.run([str(bundle / "bin/histmersion-server"), "--plugins", str(inventory)], env=environment,
                            cwd=home, capture_output=True, text=True, timeout=900)
    rows = [line.split("\t") for line in inventory.read_text().splitlines()] if inventory.is_file() else []
    said = [line for line in (answer.stdout + answer.stderr).splitlines()
            if line.strip() and not line.startswith("WARNING")]
    return {"exit": answer.returncode, "plugins": [row[1:] for row in rows if row and row[0] == "plugin"],
            "spi": next((row[1] for row in rows if row and row[0] == "spi"), None), "said": said[-15:]}


def report(record):
    lines = ["# Cut-over handoff plan (dry run: nothing outside the output directory was written)", ""]
    lines.append(f"config: {record['config']['source']} → {record['config']['rewritten']}"
                 f" ({'changed' if record['config']['changed'] else 'unchanged'})")
    for old, new in sorted(record["secrets"]["renamed"].items()):
        lines.append(f"  secret reference env:{old} → env:{new}")
    for name in record["secrets"]["listed"]:
        lines.append(f"  secret variable {name} listed in {SECRET_VARIABLES}")
    lines += ["  " + note for note in record["oa-index"]]
    lines += ["  " + note for note in record["access"]["notes"]]
    lines += ["  CHECK: " + flag for flag in record["access"]["flags"]]
    lines.append(f"environment: {len(record['environment']['names'])} variables kept (values in environment.json, "
                 "never printed)")
    lines += ["  " + note for note in record["environment"]["notes"]]
    archives = record["kept"]["archives"]
    lines.append(f"kept: {sum(1 for a in archives if a['area'] == 'backups')} backups, "
                 f"{sum(1 for a in archives if a['area'] == 'bundles')} bundles "
                 f"({sum(a['bytes'] for a in archives) // (1 << 20)} MiB), never moved")
    lines += [f"  {a['file']}: the candidate's backups list cannot name it" for a in archives
              if not a["listed by the candidate"]]
    for jar in record["plugins"]["installed"]:
        verdict = f"replaced by the rebuilt {', '.join(jar['rebuilt'])}" if jar["rebuilt"] else "NOT rebuilt"
        lines.append(f"plugin {jar['file']} ({', '.join(jar['ids']) or 'no plugin manifest'}): {verdict}")
    for entry in record["plugins"]["rebuilt"]:
        lines.append(f"rebuild {entry['artifact']} {entry['version']} from {entry['repository']} "
                     f"({entry['branch']} {entry['commit'][:10]})")
    checked = record.get("validated")
    if checked:
        verdict = "read the settings" if checked["exit"] == 0 else f"REFUSED the settings (exit {checked['exit']})"
        lines.append(f"candidate server --plugins: {verdict}; SPI {checked['spi']}")
        lines += ["  " + line for line in checked["said"]] if checked["exit"] != 0 else []
    return "\n".join(lines)


def isolated(home, extra):
    environment = {"PATH": "/usr/bin:/bin:/usr/sbin:/sbin:" + str(Path(shutil.which("scala-cli") or "/").parent),
                   "HOME": str(home), "TMPDIR": str(home / "tmp"), "LANG": "en_US.UTF-8",
                   "XDG_CACHE_HOME": str(home / ".cache")}
    coursier = os.environ.get("COURSIER_CACHE")
    if coursier:
        environment["COURSIER_CACHE"] = coursier
    environment.update(extra)
    return environment


def tracked_copy(repository, target):
    listed = subprocess.run(["git", "-C", str(repository), "ls-files", "-z"], capture_output=True, check=True)
    for name in listed.stdout.decode().split("\0"):
        if not name or name.startswith(("target/", "repo/", ".scala-build/", ".bsp/")):
            continue
        source = repository / name
        if source.is_file():
            destination = target / name
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, destination)


def isolated_project(project, repository_dir):
    text = project.read_text()
    rewritten = re.sub(r"(?m)^//> using repository m2Local$", f"//> using repository {repository_dir.as_uri()}", text)
    if rewritten == text:
        raise Refused(f"{project} names no m2Local repository to isolate")
    project.write_text(rewritten)


def logged(arguments, environment, cwd, log, timeout):
    with open(log, "w") as output:
        answer = subprocess.run(arguments, env=environment, cwd=cwd, stdout=output, stderr=subprocess.STDOUT,
                                timeout=timeout)
    return answer.returncode


def granted(rows):
    plugins = {}
    for row in rows:
        if row and row[0] == "plugin" and len(row) >= 5:
            detail = row[5] if len(row) > 5 else ""
            digest = UNAPPROVED.search(detail)
            plugins.setdefault(row[1], {"grants": {}})
            plugins[row[1]].update({"version": row[2], "state": row[4], "detail": detail,
                                    "awaiting": digest.group(1) if digest else None})
        elif row and row[0] == "grant" and len(row) == 4:
            plugins.setdefault(row[1], {"grants": {}})["grants"][row[2]] = row[3].split(",")
    return plugins


def awaiting(plugins):
    return {plugin: {"digest": found["awaiting"],
                     "grants": "; ".join(f"{kind} {', '.join(values)}"
                                         for kind, values in sorted(found["grants"].items())) or "none listed"}
            for plugin, found in sorted(plugins.items()) if found.get("awaiting")}


def inventory(bundle, data, config, out, java_home, home, name):
    environment = isolated(home, {
        "HISTMERSION_CONFIG": str(config), "HISTMERSION_CONFIG_DIR": str(config.parent),
        "HISTMERSION_DATA_DIR": str(data), "HISTMERSION_HOME": str(bundle), "HISTMERSION_INSTALL_DIR": str(bundle),
        "HISTMERSION_SERVICE": "none", "HISTMERSION_JVM_OPTS": f"-Xmx1g -Duser.home={home}",
        "GNUPGHOME": str(out / "gnupg"),
    })
    if java_home:
        environment["HISTMERSION_JAVA_HOME"] = str(java_home)
    report = out / f"{name}.tsv"
    code = logged([str(bundle / "bin/histmersion-server"), "--plugins", str(report)], environment, home,
                  out / f"{name}.log", 900)
    rows = [line.split("\t") for line in report.read_text().splitlines()] if report.is_file() else []
    return code, granted(rows)


def approvals(given):
    chosen = {}
    for entry in given:
        plugin, separator, digest = entry.partition("=")
        if not separator or not re.fullmatch(r"[a-z][a-z0-9-]*", plugin) or not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise Refused(f"--approve takes <plugin id>=<sha256 the report named>, not {entry}")
        chosen[plugin] = digest
    return chosen


def approved_text(text, chosen, plugins):
    lines = []
    for plugin, digest in sorted(chosen.items()):
        named = plugins.get(plugin, {}).get("awaiting")
        if named is None:
            raise Refused(f"the candidate names no grants awaiting approval for {plugin}")
        if named != digest:
            raise Refused(f"the grants of {plugin} are sha256:{named} now, not the {digest} given: read them again")
        line = f'histmersion.plugin-host.approved-grants."{plugin}" = "{digest}"'
        if line not in text.splitlines():
            lines.append(line)
    return text if not lines else text.rstrip("\n") + "\n" + "\n".join(lines) + "\n"


def approve_in_plan(config, chosen, plugins):
    if not (config.parent / "plan.json").is_file():
        raise Refused(f"{config} is not a planned settings file (no plan.json beside it): approvals go into a plan, "
                      "never into the settings in use")
    config.write_text(approved_text(config.read_text(), chosen, plugins))


def rebuild_plugins(bundle, repositories, out, java_home, config, home, installed_from=None, approve=None):
    if approve and not (config.parent / "plan.json").is_file():
        raise Refused(f"{config} is not a planned settings file (no plan.json beside it): approvals go into a plan, "
                      "never into the settings in use")
    if java_home is None or not (Path(java_home) / "bin" / "java").is_file():
        raise Refused(f"--java-home (or JAVA_HOME) must name the pinned JDK the plugins are tested and published on, "
                      f"not {java_home}")
    out = fresh_output(out, home)
    out.mkdir(parents=True)
    scratch_home = out / "home"
    (scratch_home / "tmp").mkdir(parents=True)
    maven = out / "m2"
    shutil.copytree(bundle / "maven", maven)
    data = out / "data"
    (data / "plugins").mkdir(parents=True)
    cli = isolated(scratch_home, {
        "HISTMERSION_INSTALL_DIR": str(bundle), "HISTMERSION_HOME": str(bundle),
        "HISTMERSION_DATA_DIR": str(data), "HISTMERSION_CONFIG": str(config),
        "HISTMERSION_SERVICE": "none", "HISTMERSION_JAVA_HOME": str(java_home),
        "HISTMERSION_CLI_JVM_OPTS": f"-Xmx512m -Duser.home={scratch_home}",
        "HISTMERSION_JVM_OPTS": f"-Xmx1g -Duser.home={scratch_home}",
        "GNUPGHOME": str(out / "gnupg"),
    })
    histmersion = str(bundle / "bin/histmersion")
    previous = []
    if installed_from is not None:
        for jar in plugin_jars(installed_from):
            shutil.copy2(installed_from / "plugins" / jar["file"], data / "plugins" / jar["file"])
            previous.append(jar)
    rebuilt_ids = {project_coordinates(repository)[0].removeprefix("histmersion-plugin-")
                   for repository in repositories}
    removed = []
    for jar in previous:
        if set(jar["ids"]) & rebuilt_ids:
            code = logged([histmersion, "plugin", "rm", jar["file"]], cli, scratch_home,
                          out / f"rm-{jar['file']}.log", 600)
            removed.append({"file": jar["file"], "exit": code})
    results = []
    for repository in repositories:
        name, version = project_coordinates(repository)
        source = out / "src" / repository.name
        tracked_copy(repository, source)
        isolated_project(source / "project.scala", maven)
        environment = isolated(scratch_home, {"JAVA_HOME": str(java_home)})
        published = out / "repo"
        result = {"artifact": name, "version": version, "source": str(source)}
        result["test"] = logged(["scala-cli", "--power", "test", ".", "--server=false"], environment, source,
                                out / f"{repository.name}-test.log", 3600)
        result["publish"] = logged(["scala-cli", "--power", "publish", ".", "--server=false",
                                    "--publish-repository", str(published)], environment, source,
                                   out / f"{repository.name}-publish.log", 3600)
        jar = published / "com/histmersion" / f"{name}_3" / version / f"{name}_3-{version}.jar"
        result["jar"] = str(jar) if jar.is_file() else None
        if result["jar"]:
            result["sha256"] = hashlib.sha256(jar.read_bytes()).hexdigest()
            result["add"] = logged([histmersion, "plugin", "add", str(jar), "--yes"], cli,
                                   scratch_home, out / f"{repository.name}-add.log", 1800)
            added = (out / f"{repository.name}-add.log").read_text(errors="replace")
            result["described"] = [line.strip() for line in added.splitlines() if line.strip().startswith("plugin ")]
        results.append(result)
    inventoried, plugins = inventory(bundle, data, config, out, java_home, scratch_home, "grants")
    chosen = approvals(approve or [])
    if chosen:
        approve_in_plan(config, chosen, plugins)
        inventoried, plugins = inventory(bundle, data, config, out, java_home, scratch_home, "grants-approved")
    for result in results:
        plugin = result["artifact"].removeprefix("histmersion-plugin-")
        result["grants"] = plugins.get(plugin)
    preflight = logged([histmersion, "plugin", "rebuild", "--check"], cli, scratch_home, out / "preflight.log", 1800)
    listed = sorted(path.name for path in (data / "plugins").glob("*.jar"))
    record = {"bundle": str(bundle), "config": str(config), "plugins": results, "installed": listed,
              "previous": previous, "removed": removed, "preflight": preflight, "inventory": inventoried,
              "approved": chosen,
              "awaiting": awaiting(plugins),
              "preflight-said": [line.strip() for line in (out / "preflight.log").read_text(errors="replace")
                                 .splitlines() if line.strip() and not line.startswith("WARNING")][-12:]}
    (out / "plugins.json").write_text(json.dumps(record, indent=2, sort_keys=True) + "\n")
    return record


def apply(plan_dir, config_target, plist_target, home):
    record = json.loads((plan_dir / "plan.json").read_text())
    stamp = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime())
    if hashlib.sha256(config_target.read_bytes()).hexdigest() != record["config"]["sha256"]:
        raise Refused(f"{config_target} changed since the plan was made; plan again")
    environment = json.loads((plan_dir / "environment.json").read_text())
    if plist_target is not None:
        if record["environment"]["sha256"] != hashlib.sha256(plist_target.read_bytes()).hexdigest():
            raise Refused(f"{plist_target} changed since the plan was made; plan again")
        with open(plist_target, "rb") as source:
            document = plistlib.load(source)
        label = document.get("Label")
        if sys.platform == "darwin" and label and subprocess.run(
                ["/bin/launchctl", "print", f"gui/{os.getuid()}/{label}"], capture_output=True).returncode == 0:
            raise Refused(f"the service {label} is loaded; stop it first (runbook §5.4)")
        backup = plist_target.with_name(plist_target.name + f".before-next-{stamp}")
        shutil.copy2(plist_target, backup)
        document["EnvironmentVariables"] = environment
        with open(plist_target, "wb") as target:
            plistlib.dump(document, target)
    backup = config_target.with_name(config_target.name + f".before-next-{stamp}")
    shutil.copy2(config_target, backup)
    shutil.copyfile(plan_dir / "histmersion.conf", config_target)
    return backup


def main(argv):
    parser = argparse.ArgumentParser(description="The cut-over handoff of the user's settings, data and plugins.")
    commands = parser.add_subparsers(dest="command", required=True)
    planned = commands.add_parser("plan", help="write the rewritten settings and the report into a fresh directory")
    planned.add_argument("--config", type=Path, required=True)
    planned.add_argument("--environment", type=Path, help="the LaunchAgent plist (or a JSON object of variables)")
    planned.add_argument("--kit", type=Path, required=True, help="the candidate bundle's kit/")
    planned.add_argument("--data", type=Path, help="the data directory, read only: backups, bundles, plugins")
    planned.add_argument("--plugin", type=Path, action="append", default=[], help="a rebuilt plugin's repository")
    planned.add_argument("--secrets", choices=("rename", "list"), default="rename")
    planned.add_argument("--validate-with", type=Path,
                         help="a candidate bundle whose server reads the planned settings")
    planned.add_argument("--java-home", type=Path, default=os.environ.get("JAVA_HOME"))
    planned.add_argument("--out", type=Path, required=True)
    plugins = commands.add_parser("plugins", help="test, publish and add the rebuilt plugins in an isolated data dir")
    plugins.add_argument("--bundle", type=Path, required=True)
    plugins.add_argument("--plugin", type=Path, action="append", required=True)
    plugins.add_argument("--config", type=Path, required=True, help="the planned settings file")
    plugins.add_argument("--java-home", type=Path, default=os.environ.get("JAVA_HOME"))
    plugins.add_argument("--installed", type=Path,
                         help="a data directory whose plugin jars are copied first, read only, then replaced")
    plugins.add_argument("--out", type=Path, required=True)
    plugins.add_argument("--approve", action="append", default=[], metavar="ID=SHA256",
                         help="approve a rebuilt plugin's grants, by the digest a first run reported after you read "
                              "them; written into the planned settings (--config inside a plan directory)")
    applied = commands.add_parser("apply", help="write a plan over the settings file and service, keeping backups")
    applied.add_argument("--plan", type=Path, required=True)
    applied.add_argument("--config-target", type=Path, required=True)
    applied.add_argument("--plist-target", type=Path)
    options = parser.parse_args(argv)
    home = Path(pwd.getpwuid(os.getuid()).pw_dir)
    try:
        if options.command == "plan":
            record = plan(options.config, options.environment, options.kit, options.data,
                          [path.resolve() for path in options.plugin], options.out, options.secrets, home,
                          options.validate_with.resolve() if options.validate_with else None, options.java_home)
            print(report(record))
            if record.get("validated", {}).get("exit", 0) != 0:
                return 3
        elif options.command == "plugins":
            record = rebuild_plugins(options.bundle.resolve(), [path.resolve() for path in options.plugin],
                                     options.out, options.java_home, options.config.resolve(), home,
                                     options.installed.resolve() if options.installed else None, options.approve)
            print(json.dumps(record, indent=2, sort_keys=True))
            for plugin, waiting in record["awaiting"].items():
                print(f"grants of {plugin} await approval ({waiting['grants']}): after reading them, "
                      f"run again with --approve {plugin}={waiting['digest']}", file=sys.stderr)
            failed = [p["artifact"] for p in record["plugins"]
                      if p.get("test") or p.get("publish") or p.get("add") or not p.get("jar")]
            failed += [r["file"] for r in record["removed"] if r["exit"]]
            failed += ["the pre-flight"] if record["preflight"] else []
            if failed:
                print("failed: " + ", ".join(failed), file=sys.stderr)
                return 1
        else:
            backup = apply(options.plan, options.config_target, options.plist_target, home)
            print(f"applied; the previous settings file is {backup}")
    except Refused as refused:
        print(f"refused: {refused}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
