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


def write(directory, public_url):
    content = json.dumps({"mcpServers": {"histmersion": {
        "type": "http", "url": endpoint(public_url)}}}, indent=2) + "\n"
    root = Path(directory).resolve(strict=True)
    outputs = [root / ".mcp.json", root / "plugin" / ".mcp.json"]
    for path in outputs:
        if path.is_symlink() or path.parent.is_symlink():
            raise ValueError("refusing a symlinked MCP output")
    for path in outputs:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", nargs="?", default=".")
    args = parser.parse_args()
    public = os.environ.get("HISTMERSION_PUBLIC_URL")
    if not public:
        parser.error("set HISTMERSION_PUBLIC_URL to the configured public URL")
    try:
        write(args.directory, public)
    except (ValueError, OSError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
