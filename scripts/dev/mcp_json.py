#!/usr/bin/env python3
import argparse
import json
import os
from pathlib import Path
from urllib.parse import urlsplit


def endpoint(public_url):
    url = urlsplit(public_url)
    if (url.scheme not in {"http", "https"} or not url.hostname or url.username is not None
            or url.password is not None or "?" in public_url or "#" in public_url or "\\" in public_url
            or any(c.isspace() or ord(c) < 32 for c in public_url)):
        raise ValueError("HISTMERSION_PUBLIC_URL must be an HTTP(S) URL without credentials, query or fragment")
    url.port
    return public_url.rstrip("/") + "/mcp"


def owner_key_file(environment):
    configured = environment.get("HISTMERSION_CONFIG", "").strip()
    home = environment.get("HOME", "")
    if configured:
        if configured == "~" or configured.startswith("~/"):
            configured = home + configured[1:]
        return Path(configured).parent / "owner.key"
    base = environment.get("XDG_CONFIG_HOME", "").strip() or f"{home}/.config"
    return Path(base) / "histmersion" / "owner.key"


def key(environment):
    for variable in ("HISTMERSION_TOKEN", "HISTMERSION_API_KEY"):
        value = environment.get(variable, "").strip()
        if value:
            return value
    path = owner_key_file(environment)
    try:
        lines = [line.strip() for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]
    except OSError:
        lines = []
    if not lines:
        raise ValueError(f"no API key: start the server once (it writes {path}), or set HISTMERSION_TOKEN")
    if any(c.isspace() or ord(c) < 32 or c == '"' for c in lines[0]):
        raise ValueError(f"the key in {path} is malformed")
    return lines[0]


def write(directory, public_url, api_key):
    content = json.dumps({"mcpServers": {"histmersion": {
        "type": "http", "url": endpoint(public_url),
        "headers": {"Authorization": f"Bearer {api_key}"}}}}, indent=2) + "\n"
    root = Path(directory).resolve(strict=True)
    outputs = [root / ".mcp.json", root / "plugin" / ".mcp.json"]
    for path in outputs:
        if path.is_symlink() or path.parent.is_symlink():
            raise ValueError("refusing a symlinked MCP output")
    for path in outputs:
        path.parent.mkdir(parents=True, exist_ok=True)
        descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        os.fchmod(descriptor, 0o600)
        with os.fdopen(descriptor, "w", encoding="utf-8") as output:
            output.write(content)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", nargs="?", default=".")
    args = parser.parse_args()
    public = os.environ.get("HISTMERSION_PUBLIC_URL")
    if not public:
        parser.error("set HISTMERSION_PUBLIC_URL to the configured public URL")
    try:
        write(args.directory, public, key(os.environ))
    except (ValueError, OSError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
