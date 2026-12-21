# Installing

This guide describes **next**, the Histmersion rewrite. It is still being assembled. There is no
complete next release bundle at this revision. Keep using your existing installation until a
release has passed its installation checks. Do not run the old source installer against next.

A **bundle** is the folder containing the program and the other programs it needs: PostgreSQL
with PostGIS for the collection, and a converter for reading PDFs and scans. Next keeps the same
separation between the program, your settings and your collection.

## What goes where

| item | macOS | Linux |
|---|---|---|
| program | `~/Applications/Histmersion/` | `~/.local/opt/histmersion/` |
| collection, logs, backups and plugins | `~/Library/Application Support/Histmersion/` | `~/.local/share/histmersion/` |
| settings | `~/.config/histmersion/histmersion.conf` | `~/.config/histmersion/histmersion.conf` |

These are the intended installed locations. The release installer must preserve an existing
settings file and collection. Moving an existing collection to next is a separate, supervised
migration; installing the program is not permission to migrate your data.

## Before the first start

Next requires an explicit database address, `histmersion.db.url`. It has no default. An installer
may fill it in for its bundled database only when you have not supplied one. An existing address
must stay unchanged. See [Configuration](../reference/configuration.md).

The server's default address is <http://localhost:8000>. It listens on your computer only. To let
other devices reach it, read [Who can reach your server](../how-to/access.md) first.

## Release status

The release work includes three ways to run the server: a ready-made native program, a native
program linked with your plugins, and Java (JVM) mode. Their installers, downloads and fallback
behavior are awaiting packaging acceptance. Follow the instructions supplied with the eventual
next release; the old `just install` recipe is not available in this checkout.

Contributors can build and run the Java version now; see [Contributing](../contributing/index.md).
The [packaging acceptance ledger](https://github.com/histmersion/histmersion/blob/next/rewrite/m11/acceptance.md)
records which parts of a release have actually been tested.

## Check a running server

When you have a running next server and its command line program:

```bash
histmersion health
histmersion about
histmersion --help
```

`health` checks the database connection and schema. `about` describes the running server. Open
its address in your browser and follow [First steps](first-steps.md).

## Stopping and removing it

Use the stop and uninstall instructions shipped with your release. Keep a backup before removing
any data. A program uninstall and deleting your collection are separate choices; see
[Backups, exports and moving a collection](../how-to/backup-and-bundles.md).
