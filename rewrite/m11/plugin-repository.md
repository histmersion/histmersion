# S4: the installed plugin repository

Build the repository from next with `sbt --client "server/pluginRepo"`. The output is
`target/bundle/plugin-repository/`, with `maven/`, a portable offline compiler/test toolchain under `tools/`,
and `SHA256SUMS`. This task compiles JVM jars only. It never builds or runs a native image or reaches an install.
S6 copies `maven/` into a complete bundle; the offline toolchain is also usable as a separate CI check artifact.

The Maven repository contains `com.histmersion:histmersion-plugin-api_3`, its sources and POM,
`histmersion-plugin-platform_3`, and `histmersion-plugin-testkit_3` with its sources and POM. Their revision is
the build's API revision. Every transitive Histmersion compile/provided dependency of the API and testkit is
published from this build too, including sources. Test fixtures never enter that dependency closure.
Third-party dependencies remain ordinary Maven dependencies in these POMs. Resolved snapshot jars and their
original POMs also enter the installed repository, so the pinned upstream builds need no developer repository.
Offline verification ships the complete set of resolved third-party jars separately in `tools/lib/`;
it needs neither Maven Central nor a previously populated user cache.

`modules/plugin-api/plugin-platform.txt` records the public platform coordinates. `server/pluginPlatformCheck`
requires each recorded version to equal the server's resolved Runtime version, and refuses absent libraries and
conflicting versions. Server test compilation and repository production require this check. Upgrades update the
contract deliberately; the platform POM is generated only after that comparison succeeds.

The generated project uses `m2Local`. `histmersion plugin repo` prints the installed repository path;
`histmersion plugin repo --m2` copies it into the current user's Maven repository. `plugin new` also installs
those artifacts, as master does; identical artifacts keep their modification times. The install is selected
from the configured path, the running executable's parent install, or the platform's default user install.
The check below supplies its own isolated home and never uses the caller's repository.

`histmersion plugin kinds` enumerates the current templates. `histmersion plugin new my-plugin --kind secret-vault`
creates a project in `my-plugin`; `--dir` and `--package` override the location and Scala package. An existing
directory is refused. Main sources depend only on the API and platform, compile-only. Tests use the actual host's
testkit. Main sources use safe mode, capture checking, separation checking and explicit nulls; tests keep the same
checking with safe mode absent. Neither publication nor an ordinary API consumer needs `-experimental`.

The kind table is compared with every `Registry` declaration on `Plugin.Context` during CLI resource generation.
At this base it includes source fetchers, source collections, event catalogues, gazetteer sources, site type
refiners, media collections, HTTP AI providers and secret vaults. Adding a registry without a corresponding
template fails compilation. AI runtimes remain pending M9 S5's SPI and are not represented by an empty success.

Run the complete offline check with:

```sh
bash scripts/bundle/plugin-template-check.sh target/bundle/plugin-repository
```

The check verifies every staged checksum, uses a disposable home and empty dependency caches under `target/`,
copies the Maven repository through the CLI, generates every registered kind through `plugin new`, compiles main
and test sources separately with the pinned compiler, and runs each MUnit suite through JUnit. It also compiles
an ordinary API consumer without experimental flags and publishes each plugin's classes/resources and POM into
an isolated Maven layout. No dependency resolver is invoked: all compiler and test jars come from the stage's
relative classpath manifests. Java processes have a 1 GiB heap limit and a three-minute timeout.

This verifies the generated source and offline jar/POM packaging. A separate cold-cache Scala CLI 1.19.0
test/publish of the secret-vault template passed in an isolated home and Maven repository. That check uses
public dependency downloads; the offline checker does not run Scala CLI's resolver or publisher. Native loading,
relinking and the release's complete M9 kind matrix remain the dependent slices' acceptance evidence.
