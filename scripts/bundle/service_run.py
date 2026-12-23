import argparse
import os
from pathlib import Path
import plistlib
import re
import subprocess
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))

from installer_state import unit_words  # noqa: E402

DEFAULT_PATH = "/usr/bin:/bin:/usr/sbin:/sbin"
SECRET = re.compile(r"KEY|TOKEN|SECRET|PASS|CREDENTIAL|AUTH|COOKIE|SESSION")


class Refused(Exception):
    pass


def platform_of(name):
    return "macos" if name == "darwin" else "linux"


def default_label(platform, environment):
    if platform == "macos":
        return environment.get("HISTMERSION_SERVICE_LABEL", "com.histmersion.server")
    return environment.get("HISTMERSION_SERVICE_UNIT", "histmersion.service")


def default_file(platform, label, environment):
    if "HISTMERSION_SERVICE_FILE" in environment:
        return Path(environment["HISTMERSION_SERVICE_FILE"])
    home = Path(environment["HOME"])
    if platform == "macos":
        return home / "Library/LaunchAgents" / (label + ".plist")
    return Path(environment.get("XDG_CONFIG_HOME", str(home / ".config"))) / "systemd/user" / label


def from_plist(path):
    document = plistlib.loads(path.read_bytes())
    arguments = document.get("ProgramArguments") or []
    if not arguments:
        raise Refused(f"{path} names no ProgramArguments")
    return {
        "program": arguments[0],
        "arguments": list(arguments[1:]),
        "directory": document.get("WorkingDirectory"),
        "environment": dict(document.get("EnvironmentVariables") or {}),
    }


def from_unit(path):
    program, arguments, directory, environment = None, [], None, {}
    for line in path.read_text().splitlines():
        key, _, value = line.partition("=")
        if key == "ExecStart":
            words = [word.replace("$$", "$").replace("%%", "%") for word in unit_words(value)]
            if words:
                program, arguments = words[0], words[1:]
        elif key == "WorkingDirectory":
            words = unit_words(value)
            directory = words[0].replace("%%", "%") if words else None
        elif key == "Environment":
            if not value.strip():
                environment.clear()
            for item in unit_words(value):
                name, sep, setting = item.partition("=")
                if sep:
                    environment[name] = setting.replace("%%", "%")
        elif key == "EnvironmentFile":
            raise Refused(f"{path} reads an EnvironmentFile; reinstall so every setting is an Environment= line")
    if program is None:
        raise Refused(f"{path} names no ExecStart")
    return {"program": program, "arguments": arguments, "directory": directory, "environment": environment}


def service(platform, path):
    if not path.is_file():
        raise Refused(f"no installed service file at {path}; install first (the installer's --no-start is enough)")
    return from_plist(path) if platform == "macos" else from_unit(path)


def running(platform, label, run=subprocess.run):
    if platform == "macos":
        found = run(["launchctl", "print", f"gui/{os.getuid()}/{label}"], capture_output=True, text=True)
        return found.returncode == 0 and re.search(r"^\s*state = running\s*$", found.stdout, re.M) is not None
    found = run(["systemctl", "--user", "is-active", "--quiet", label], capture_output=True, text=True)
    return found.returncode == 0


def environment_of(found):
    environment = dict(found["environment"])
    environment.setdefault("PATH", DEFAULT_PATH)
    return environment


def shown(name, value):
    return f"<hidden, {len(value)} chars>" if SECRET.search(name) else value


def command(found, program, arguments):
    return [program or found["program"], *arguments]


def parsed(argv):
    parser = argparse.ArgumentParser(
        description="Run one server command (for example --correct-spans or --data-check URL REPORT) in the "
        "foreground under the installed service's environment and working directory, read from the LaunchAgent "
        "plist or the systemd user unit the installer wrote. Refuses while the service runs; exits with the "
        "command's own status, or 2 when it cannot run it.")
    parser.add_argument("--platform", choices=("macos", "linux"))
    parser.add_argument("--service-file", type=Path)
    parser.add_argument("--label")
    parser.add_argument("--program")
    parser.add_argument("arguments", nargs=argparse.REMAINDER)
    options = parser.parse_args(argv)
    if options.arguments[:1] == ["--"]:
        options.arguments = options.arguments[1:]
    if not options.arguments:
        parser.error("name the server command after --, for example: -- --correct-spans")
    return options


def main(argv, environment=os.environ, system=sys.platform, run=subprocess.run, out=sys.stdout):
    options = parsed(argv)
    platform = options.platform or platform_of(system)
    label = options.label or default_label(platform, environment)
    path = options.service_file or default_file(platform, label, environment)
    try:
        found = service(platform, path)
        if running(platform, label, run):
            raise Refused(f"the service {label} is running; stop it first, this command needs the database to itself")
        argv = command(found, options.program, options.arguments)
        env = environment_of(found)
        print(f"→ {' '.join(argv)}", file=out)
        print(f"  service file: {path}", file=out)
        print(f"  working directory: {found['directory'] or '(unchanged)'}", file=out)
        for name in sorted(env):
            print(f"  {name}={shown(name, env[name])}", file=out)
        out.flush()
        return run(argv, env=env, cwd=found["directory"] or None).returncode
    except Refused as refused:
        print(f"service-run: {refused}", file=sys.stderr)
        return 2
    except (OSError, ValueError, plistlib.InvalidFileException) as failure:
        print(f"service-run: {failure}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
