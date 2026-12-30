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

The report ends with what your settings name but no installed plugin provides: an id in
`plugins.order`, a settings block, a fetcher in the acquisition chain (`acquire.chain`) or an AI
provider in a model chain, each with where it is named.

A `histmersion.plugins.<id>` block whose plugin is not installed is ignored. The plugins report lists
it there and among its warnings ("settings for `oa-index`, a plugin that is not installed: ignored"), and the
server log names it at every start and reload, so you can remove or rename it
by hand. This is what happens to the block of the former `oa-index` plugin: its settings no longer
apply to the four `oa-*` fetchers, which read only their own blocks.

## Installing a plugin of your own

Next has a new plugin interface. Plugins compiled for master need rebuilding against it; the
server refuses a plugin built for another interface generation. These commands manage the
plugins of the install on this machine. They change files and the server binary, never the
database:

```bash
histmersion plugin add ./my-plugin-0.1.0.jar        # a jar, with the .pom beside it
histmersion plugin add com.example::my-plugin:0.1.0  # or from a Maven repository
histmersion plugin list
histmersion plugin status
histmersion plugin rebuild
```

`plugin add` copies the jar (and its POM) into the plugins folder of your data directory, resolves
the libraries its POM lists (except those Histmersion already ships; a newer version of one of
those is refused), and loads it once on the JVM with your settings. It shows the plugin's id,
version, interface generation, what it registers and the hosts, folders and programs it asks
for, then asks before installing (`--yes` answers for you). A jar that provides the same plugin
replaces the older one. `--repo` names another Maven repository; the default list is
`histmersion.cli.plugins.maven-repos`. `plugin rm <id or file>` removes one.

The server only uses plugins that are linked into it. `plugin rebuild` links the server again
with the plugins folder: it checks that every plugin registers on the JVM first, builds the new
binary, checks that it registers the same plugins, swaps it in, restarts the service and waits
for it to answer; if anything fails the previous binary stays or comes back. A native link needs
GraalVM (`histmersion-toolchain install`) and about 16 GB of memory. `plugin rebuild --jvm`
switches to JVM mode instead: no build, and plugins are found at each start. `plugin rebuild
--check` runs the checks alone, and `plugin rollback` puts the previous binary back.
`plugin status` says whether the binary was linked with the plugins folder as it is now.

With GPG provenance set up, `plugin add` and `plugin rm` sign the plugins folder again, and the
service refuses a plugin dropped in by hand until `plugin add` approves it.

For authors, [Developing plugins](developing.md) describes the current interface and tests. The
[release ledger](https://github.com/histmersion/histmersion/blob/next/rewrite/m11/acceptance.md)
tracks the remaining packaging checks.

## Trust and access

A plugin runs in the server's process. Install only code you trust. Next gives a plugin only the
network hosts, file locations, external programs and registration kinds declared in its grants
manifest. These limits reduce accidental access; they do not make arbitrary third-party code safe.

A plugin you add whose grants reach outside the server (network hosts, folders, programs, endpoints,
commands) does not register until you approve those grants once. `histmersion plugins` lists it as
failed with the digest of its grants; read the plugin's grants manifest, then run

```bash
histmersion plugin approve <id>
```

with your owner key (the assistant key cannot approve). It writes the digest to
`plugin-host.approved-grants.<id>` and reloads the plugins. In a native install a plugin you have just
added is not in the running binary yet: `plugin add` already shows its grants and digest, and
`plugin approve <id>` reads them from the added plugins on the JVM (`histmersion-relink --inventory`),
shows them again, and writes the same setting through the server; then `plugin rebuild` links it. A new version that changes its grants has a
new digest and needs approving again. The plugins Histmersion ships need no approval, and a plugin's
grants are read from its own jar only: a grants file another jar also carries is refused.

The host checks downloaded copies and their licences. A plugin does not override the rules on
legal acquisition. See [Responsible use](../responsible-use.md).

## Plugins and secrets

Each plugin reads its own settings block. Put credentials there as a reference to an environment
variable or password-manager entry, rather than the password itself. A vault plugin must be
enabled before another plugin can use its references. See
[Credentials and secrets](../how-to/credentials.md). A failed setting or secret lookup is reported
for that plugin; inspect the report rather than assuming it registered.
