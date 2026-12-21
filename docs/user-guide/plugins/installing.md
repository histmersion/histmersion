# Installing plugins

A **plugin** adds a service to Histmersion: a place to find papers, a book collection, pictures,
events, a gazetteer (a list of places), a password manager or an AI provider.

## Check what is available

```bash
histmersion plugins
```

This lists the plugins and the kinds they registered in the current settings generation. A plugin
may be disabled or may have failed to register; the report distinguishes these cases.

Built-in plugins are configured under `histmersion.plugins.<id>` in your settings file. Their
`enabled` setting switches them on or off. Each plugin has its own settings; use the defaults
that come with that plugin and [Configuration](../reference/configuration.md). After editing the
file, ask the server to read it again:

```bash
histmersion config reload
```

Read the reload report: changes that require a restart do not take effect immediately.

## Third-party plugins in next

Next has a new plugin interface. Plugins compiled for master need rebuilding. The next release's
plugin repository, templates and install/relink commands are still being assembled. This checkout
does not provide master's `histmersion plugin add`, `plugin new` or `plugin rebuild` commands.
Do not install an old jar into a next server as a substitute.

For authors, [Developing plugins](developing.md) describes the current interface and tests. The
[release ledger](https://github.com/histmersion/histmersion/blob/next/rewrite/m11/acceptance.md)
tracks the remaining packaging checks.

## Trust and access

A plugin runs in the server's process. Install only code you trust. Next gives a plugin only the
network hosts, file locations, external programs and registration kinds declared in its grants
manifest. These limits reduce accidental access; they do not make arbitrary third-party code safe.

The host checks downloaded copies and their licences. A plugin does not override the rules on
legal acquisition. See [Responsible use](../responsible-use.md).

## Plugins and secrets

Each plugin reads its own settings block. Put credentials there as a reference to an environment
variable or password-manager entry, rather than the password itself. A vault plugin must be
enabled before another plugin can use its references. See
[Credentials and secrets](../how-to/credentials.md). A failed setting or secret lookup is reported
for that plugin; inspect the report rather than assuming it registered.
