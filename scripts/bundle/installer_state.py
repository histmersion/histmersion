import json
import os
from pathlib import Path
import plistlib
import re
import shutil
import sys


def carried(name):
    return bool(re.fullmatch(r"HISTMERSION_[A-Z0-9_]+|ANTHROPIC_API_KEY|OPENAI_API_KEY", name))


def caller(name):
    return carried(name) and name not in {
        "HISTMERSION_HOME", "HISTMERSION_INSTALL_DIR", "HISTMERSION_BIN_DIR",
        "HISTMERSION_BUILD", "HISTMERSION_SERVICE", "HISTMERSION_SERVICE_FILE",
        "HISTMERSION_SERVICE_LABEL", "HISTMERSION_SERVICE_UNIT", "HISTMERSION_SERVER_URL",
        "HISTMERSION_CODESIGN_IDENTITY", "HISTMERSION_CODESIGN_KEYCHAIN",
    } and not name.startswith(("HISTMERSION_RELINK_", "HISTMERSION_GRAALVM_"))


def linux_values(unit):
    values = {}
    if unit.exists():
        for line in unit.read_text().splitlines():
            if line.startswith("Environment="):
                if not line.partition("=")[2].strip():
                    values.clear()
                for item in unit_words(line.partition("=")[2]):
                    key, sep, value = item.partition("=")
                    if sep and carried(key):
                        values[key] = value.replace("%%", "%")
            if line.startswith("EnvironmentFile="):
                raise ValueError("EnvironmentFile must be migrated to Environment= before reinstall")
    return values


def linux_environment(unit, directory):
    values = linux_values(unit)
    values.update({k: v for k, v in os.environ.items() if caller(k)})
    directory.mkdir(parents=True, exist_ok=True)
    for key, value in values.items():
        (directory / key).write_text(value)


def unit_words(text):
    words = re.findall(r'"(?:\\.|[^"\\])*"|\'[^\']*\'|[^\s]+', text)
    result = []
    for word in words:
        if word.startswith('"'):
            word = json.loads(re.sub(r"\\.", lambda m: " " if m.group() == r"\s" else m.group(), word))
        elif word.startswith("'"):
            word = word[1:-1]
        result.append(word)
    return result


def has_db_url(text):
    tokens = re.findall(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\$\{[^}]*\}|//[^\n]*|\#[^\n]*|[{}=:,.]|[^\s{}=:,.]+', text)
    tokens = [t for t in tokens if not t.startswith(("#", "//"))]
    stack = [()]
    found = False
    uncertain = False
    i = 0
    while i < len(tokens):
        token = tokens[i]
        if token == "}":
            if len(stack) > 1:
                stack.pop()
            i += 1
            continue
        if token == "include":
            uncertain = True
        if token in "{=:,.":
            i += 1
            continue
        parts = []
        j = i
        while j < len(tokens):
            part = tokens[j]
            if part.startswith('"'):
                try:
                    part = json.loads(part)
                except ValueError:
                    break
            parts.append(part)
            j += 1
            if j < len(tokens) and tokens[j] == ".":
                j += 1
            else:
                break
        if j < len(tokens) and tokens[j] in ("=", ":", "{"):
            path = stack[-1] + tuple(parts)
            if path == ("histmersion", "db", "url"):
                found = True
            if tokens[j] != "{":
                j += 1
            if j < len(tokens) and tokens[j] == "{":
                stack.append(path)
                j += 1
            elif path in (("histmersion",), ("histmersion", "db")):
                uncertain = True
            i = j
        else:
            i += 1
    if not found and uncertain:
        raise ValueError("cannot prove db.url absent through includes/substitutions; set it explicitly")
    return found


def configure(template, path, envdir):
    path = path.expanduser()
    if path.is_symlink():
        raise ValueError("refusing to edit a symlink config")
    existed = path.exists()
    text = path.read_text() if existed else template.read_text()
    override = envdir / "HISTMERSION_DB_URL"
    if not (override.exists() and override.read_text().strip()) and not has_db_url(text):
        portfile = envdir / "HISTMERSION_PG_PORT"
        port = portfile.read_text() if portfile.exists() else "5433"
        if not port.isdecimal() or not 1 <= int(port) <= 65535:
            raise ValueError("invalid bundled PostgreSQL port")
        text += '\nhistmersion.db.url = "jdbc:postgresql://127.0.0.1:' + port + '/histmersion"\n'
    if not existed or text != path.read_text():
        path.parent.mkdir(parents=True, exist_ok=True)
        if existed:
            backup = path.with_name(path.name + ".bak")
            suffix = 1
            while backup.exists() or backup.is_symlink():
                backup = path.with_name(path.name + ".bak." + str(suffix))
                suffix += 1
            with backup.open("xb") as output:
                os.chmod(backup, 0o600)
                output.write(path.read_bytes())
        temporary = path.with_name(path.name + ".installing")
        with temporary.open("x", encoding="utf-8") as output:
            os.chmod(temporary, path.stat().st_mode & 0o777 if existed else 0o600)
            output.write(text)
        temporary.replace(path)
    print("  config file: " + str(path) + " (kept explicit URL or supplied bundled URL)")


def quote(value, command=False):
    if command and re.fullmatch(r"[/A-Za-z0-9._-]+", value):
        return value
    value = value.replace("%", "%%").replace("\\", "\\\\").replace('"', '\\"')
    value = value.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
    if command:
        value = value.replace("$", "$$")
    return '"' + value + '"'


def service(kind, path, program, dest, data, envdir, label):
    values = {p.name: p.read_text() for p in envdir.iterdir() if p.is_file()}
    values["HISTMERSION_DATA_DIR"] = str(data)
    values["HOME"] = os.environ["HOME"]
    for key, suffix in (("XDG_CONFIG_HOME", ".config"), ("XDG_DATA_HOME", ".local/share"), ("XDG_CACHE_HOME", ".cache")):
        values[key] = os.environ.get(key, str(Path(values["HOME"]) / suffix))
    if "GNUPGHOME" in os.environ:
        values["GNUPGHOME"] = os.environ["GNUPGHOME"]
    if kind == "macos":
        content = plistlib.dumps({
            "Label": label, "ProgramArguments": [program], "WorkingDirectory": str(dest),
            "EnvironmentVariables": values, "RunAtLoad": True,
            "KeepAlive": {"SuccessfulExit": False}, "ExitTimeOut": 60,
            "StandardOutPath": str(data / "logs/server.log"),
            "StandardErrorPath": str(data / "logs/server.log"),
        })
    else:
        lines = ["[Unit]", "Description=Histmersion", "After=network.target", "", "[Service]",
                 "ExecStart=" + quote(program, command=True), "WorkingDirectory=" + quote(str(dest))]
        lines += ["Environment=" + quote(k + "=" + v) for k, v in sorted(values.items())]
        lines += ["Restart=on-failure", "RestartSec=5", "TimeoutStopSec=60",
                  "StandardOutput=append:" + str(data / "logs/server.log").replace("%", "%%"),
                  "StandardError=append:" + str(data / "logs/server.log").replace("%", "%%"),
                  "", "[Install]", "WantedBy=default.target", ""]
        content = "\n".join(lines).encode()
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.is_symlink():
        raise ValueError("refusing a symlink service file")
    if path.exists():
        backup = path.with_name(path.name + ".bak")
        if backup.is_symlink():
            raise ValueError("refusing a symlink service backup")
        shutil.copy2(path, backup)
        backup.chmod(0o600)
    path.write_bytes(content)
    path.chmod(0o600)


def main(args):
    command, *args = args
    if command == "linux-env":
        linux_environment(*(Path(a) for a in args))
    elif command == "config":
        configure(*(Path(a) for a in args))
    elif command == "service":
        kind, path, program, dest, data, envdir, label = args
        service(kind, Path(path), program, Path(dest), Path(data), Path(envdir), label)
    elif command == "validate":
        home, dest, src = (Path(a).resolve() for a in args)
        if dest == home or dest in home.parents or src == dest or dest in src.parents or src in dest.parents:
            raise ValueError("unsafe or overlapping install paths")
    elif command == "remove-check":
        home, dest = (Path(a).resolve() for a in args)
        if dest == home or dest in home.parents:
            raise ValueError("refusing to remove home or its ancestors")
    elif command == "data":
        kind, filename, fallback = args
        path = Path(filename)
        values = {}
        if path.exists():
            if kind == "macos":
                values = plistlib.loads(path.read_bytes()).get("EnvironmentVariables", {})
            else:
                values = linux_values(path)
        print(values.get("HISTMERSION_DATA_DIR", fallback))
    else:
        raise ValueError("unknown installer state command")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (ValueError, OSError) as error:
        sys.exit("installer: " + str(error))
