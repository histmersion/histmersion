# Developing plugins

Next's SPI is in {{ repo_file("modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Plugin.scala") }}.
The package is `com.histmersion.plugin.api`; master used `com.histmersion.plugin`. Do not reuse a
master plugin binary or its source examples unchanged.

## The current interface

A plugin implements `Plugin`, supplies `Plugin.Info` with `Plugin.Spi.current`, and implements:

```scala
def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit]
```

The context is a capture-checked generation capability. Read settings through `Settings`, return
typed `Plugin.Failure` cases, and register contributions through the context's registries. A failed
registration discards that plugin's staged additions. The constructor must do no work.

The current registries cover secret vaults, source fetchers, source collections, event catalogues,
gazetteer sources, site-type refiners, media collections and AI providers. Use the interface of the
kind you implement; do not assume master's fixed list of template kinds is complete.

## Resources in the jar

| resource | purpose |
|---|---|
| `META-INF/services/com.histmersion.plugin.api.Plugin` | provider class with a public no-argument constructor |
| `META-INF/histmersion/plugins/<id>.conf` | plugin defaults, including `enabled` |
| `META-INF/histmersion/grants/<id>.conf` | permitted hosts, file roots, tools and registries |
| `META-INF/native-image/<group>/<artifact>/reachability-metadata.json` | dynamic resources and reflection needed by a native image |

Start with the actual fixtures: {{ repo_file("modules/plugin-fixtures/hello") }} is a small secret
vault, not master's source-fetcher example. Its service declaration, defaults and grants form a
complete example. {{ repo_file("modules/plugin-fixtures/testkit-probe") }} exercises more kinds.
Production examples live in {{ repo_file("modules/plugins") }}.

HTTP, files and processes come from the context. Declare their grants and consume them within the
generation that lends them. A denied grant produces a refusal; do not bypass it by opening the
resource directly. The host checks returned values, licences, download bounds and call deadlines.

## Testing

The current {{ repo_file("modules/plugin-testkit/src/main/scala/com/histmersion/plugin/testkit/PluginHarness.scala") }}
uses `PluginHarness.run`, lending the harness to a callback. It discovers the jar through
ServiceLoader, reads defaults and grants, and calls through the same guard as the host. Master's
`PluginHarness.load` examples no longer apply.

Use deterministic stub HTTP or trimmed public recordings, a fixed clock and stand-in secrets.
Test refusals as well as successful calls: ungranted access must not reach the network. Testkit
suites in {{ repo_file("modules/plugin-testkit/src/test") }} show the current argument types and
the available runners. Record no keys, private headers, personal information or copyrighted bodies.
See [Responsible use](../responsible-use.md).

In this checkout:

```bash
sbt --client "plugin-api/compile; plugin-testkit/testOnly *"
```

## The plugin platform

The installed Maven repository, platform POM and templates are M11 S4's release outputs. They
must use the libraries and SPI shipped by next, and be usable by an ordinary external consumer.
They are not available at this revision. Do not copy master's platform versions or enable
experimental publication flags to make an old template compile. Follow
{{ repo_file("rewrite/design/plugins.md") }} for the publication policy.

## Native images and relinking

A native image includes only the classes and resources available when linked. Adding plugin code
therefore needs a new image; JVM mode discovers plugins at startup. The next relink kit and its
install commands await S3/S4 acceptance. See [Native image](../contributing/native-image.md) and
{{ repo_file("rewrite/m11/acceptance.md") }} for evidence. Native execution is proved in CI;
do not use a local image build as a documentation check.
