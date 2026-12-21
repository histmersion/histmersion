# Troubleshooting

## First checks

```bash
histmersion health
histmersion about
histmersion --help
```

Confirm that the client points to the intended next server. `--server <url>` overrides
`cli.server-url` (`HISTMERSION_SERVER_URL`). Use the logs and service commands supplied with your
release. Master's root `just logs`, `just restart` and `just install` recipes are absent from this
checkout; see [Installing](../getting-started/install.md).

## Settings and access

| symptom | what to check |
|---|---|
| server cannot start without a database address | next requires `histmersion.db.url` / `HISTMERSION_DB_URL`; no default is supplied |
| edited setting has no effect | environment values take precedence; read `histmersion config get`, then the reload report |
| server refuses a network setup | read [Who can reach your server](../how-to/access.md); do not disable its checks |
| CLI cannot read its token file | check `cli.token-file` / `HISTMERSION_TOKEN_FILE`; `HISTMERSION_TOKEN` takes precedence |
| setting cannot be edited in the web page | included settings and substitutions can be locked; edit their source file |
| a plugin does not appear | inspect `histmersion plugins`, its enabled setting, defaults, SPI and grants; master jars need rebuilding |

The settings file is selected by `HISTMERSION_CONFIG`, otherwise
`XDG_CONFIG_HOME/histmersion/histmersion.conf` (normally `~/.config/histmersion/histmersion.conf`).
You can edit it while the server is stopped. Next's CLI has no offline `config --local` fallback.

## Where the disk space goes

The collection, stored originals, backups and map downloads can each be large. Inspect the
server's storage report before deleting anything. Never remove database files by hand. Keep
backups; [Backups and bundles](../how-to/backup-and-bundles.md) explains the different kinds of
copy. Use the map's remove-download action for disposable map data.

## Maps and text

If an online base map is blank, check the network or use a previously downloaded local map.
The collection and its text remain local. See [Working offline](../how-to/offline.md).
If a scan's text is wrong, compare it with the original page before changing a finding. Text
recognition and model summaries can both make mistakes.

## Contributor checks

Use `sbt --client "<part>/testOnly *"` to run a suite without sbt 2's result cache. When a job
needs environment variables, use `sbt --server -batch "<task>"`. Select Java 25 before the format
check. For native failures, retain the exact CI diagnostic and consult
[Native image](../contributing/native-image.md); do not retry an image build on the shared machine.

No missing class, grant or resource is a reason to suppress a check. See
[Contributing](../contributing/index.md) for the required validation.
