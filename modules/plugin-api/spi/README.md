# SPI generations

`20/plugin-api-api.txt` pins generation 20's public and protected JVM signatures. The host's `SpiSurfaceSuite`
reads the compiled API through `util.storage`, parses class files without loading classes, and compares them with
the record for `Plugin.Spi.current`. It includes class flags, parents, interfaces, member flags, descriptors,
generic signatures and declared exceptions. It conservatively includes generated public members. Method bodies,
private members and anonymous classes are excluded. As with the testkit's JVM record, TASTy-only details such as
opaque aliases, capture annotations and inline bodies need source review.

Run the check with:

```sh
sbt --client "util-plugins-infra/testOnly *SpiSurfaceSuite"
```

After reviewing a public surface change, bump `Plugin.Spi.current`, then generate its new record:

```sh
sbt --client "plugin-api/compile"
python3 scripts/dev/plugin-api-snapshot.py --classes target/out/jvm/scala-3.10.2-RC2/histmersion-plugin-api/classes
```

The generator refuses to replace a different record under the same generation. Commit the API, generation and
record together. Generation 12 adds event catalogues and gazetteer sources to the generation-scoped registries.
These kinds return data only; the host lends their implementations and any per-call HTTP handle within the guard.

Generation 13 adds `Zip.first` and root-locale `Text.lower`. Both are reviewed value facilities in API main:
they process only supplied bytes or text and return data, obtain no host authority, and retain no grant or callback.
The ZIP reader closes its in-memory stream, skips directories and Mac metadata, and returns the first usable
entry or `Broken(Garbled)`. Plugins and upstreams keep safe mode, separation checking and explicit nulls.
Generation 12's record is retained unchanged.

Generation 14 adds a staged `site-type-refiners` registry. A refiner receives Wikidata item ids and import
classes, returns typed data, and declares its HTTP interval. The host owns pacing, grants, validation and
the call budget. Gazetteer and event contributions keep their separate registries. The generation 12 and 13
records are retained unchanged.

Generation 15 adds collection file metadata (names, advertised formats and byte sizes), an explicit lending-only
access value, guarded metadata previews and batch updates. Calibre reads a batch snapshot once, keeps per-entry
failures, and writes only changed metadata when applying. Calibre supplies preview changes without writing; the default preview
returns no changes for identical metadata and refuses unsupported changes. `Text.bytes` copies an immutable byte
vector into immutable SPI bytes. It is an in-memory operation in the existing reviewed value facility: it obtains
no authority and retains no callback or grant. The generation 12, 13 and 14 records are retained unchanged.

Generation 17 adds `mediaCollections` to the generation-scoped context and the `MediaCollection` data contract.
Media items, target places/events, renditions, matching rules, Own batches and completion reports use SPI-owned
values and `Plugin.Failure`. Metadata, readiness, place/event searches, Own batches and completion run through
the host guard; the host retains grant authority and decides matching, licence admission and writes. The
`media-collections` manifest grant controls registration. All previous generation records remain unchanged.

Generation 18 exposes the host's pure `LicenceReader` through `Plugin.Context.licences`. Media plugins retain
the reader with their generation so Commons attribution checks and completed portal records use the host's
licence classification. The reader obtains no authority and admits no licence family for import: admission
remains the host's decision. Generation 17's record is retained unchanged.

Generation 19 adds `Text.decodeForm` for percent-encoded public API URL components. This pure value operation
uses the JDK UTF-8 form decoder, returns `None` for malformed escapes, and obtains or retains no authority.
It extends the existing reviewed `Text` facility so safe plugins can read Pleiades file names and Europeana
preview parameters. Generation 18's record remains unchanged.

Generation 20 adds `Plugin.Failure.Unreadable(reason)` for an individual upstream record that cannot be read.
It retains the plugin's diagnostic through the guard, separate from an access refusal or a broken plugin.
The host reports a fault and continues other records and targets. Previous generation records remain unchanged.

Generation 21 adds AI providers over HTTP: `aiProviders` in the generation-scoped context (the `ai-providers`
manifest grant), the `AiProvider` contract and its data records (`AiTurn` with its `Request`, `AiMessage`,
`AiTool`, `AiUsage`, `AiStop`, `AiCapabilities`) and `AiFailure`, the SPI's own failure of a model call, with no
kernel problem or upstream library type. A provider's `turn` borrows the host's `AiHttp` for one call: the host
limits it to the plugin's granted endpoints, fills in hidden credentials as the request leaves, and answers every
status for the provider to read. The host owns the tool loop, the answer's validation and every budget; a turn
carries the usage and stop reason they settle from. A provider may also list its models and answer `agent doctor`
with its own `AiCheck`s, offline or asking its upstream, each through the same guard and lent `AiHttp`.
A command-line runtime (`AiRuntime`, M9 S5) is an AI provider whose `step` runs a whole agent step in the person's
own CLI; the host lends `AiRun` for that step only: a scratch folder of its own, host-rendered paths (`AiRun.Path`),
and the one program its `commands` manifest grant's setting names, run with its owned process tree under the host's
bounds. `Settings.entries` reads a block of named texts (a runtime's `env`). `AiFailure` gains the plan limit with its
reset time and the command's own failures (ungranted, not started, overran). `Json.strictSchema` is the one copy of
the strict JSON Schema form OpenAI's structured outputs demand, a pure value function every provider, first-party or
not, uses for a step's answer or a tool's input. Generation 20's record remains unchanged.

Generation 22 adds `AiRuntime.plan`, the read of the person's plan behind a command-line runtime: its usage windows
(`AiRuntime.Plan.Window`: the limit, the window, the model a bucket of its own covers, the percent used, the reset time
and whether the provider refuses calls against it), the provider's refusal of ordinary use and the plan's kind. The host
asks with `AiRuntime.Plan.Request` (the probe turn's model and output tokens, the read's time) and lends `AiRun` for
that read only, so the program runs through the same `commands` grant and bounds as a step; the default answer is
`Unsupported`. The host owns the clock, the single flight per plan, the throttle and the readings' store. The
first-party Claude Code runtime reads its plan through one minimal `claude -p` turn's `rate_limit_event`, the Codex
runtime through `codex app-server`'s `account/rateLimits/read`. Generation 21's record remains unchanged.

Generation 23 adds two calls a plan read needs. `AiRun.converse` runs a program that serves requests on standard
input until it is closed: the input stays open until a line of output answers, the program exits or the timeout
passes, and the program is then stopped. The Codex runtime reads its plan through it, as `codex app-server` needs its
input open until it has answered. `AiRuntime.login` says whether the person is signed in to the plan the runtime reads
and spends (`AiRuntime.Login`: present with what the runtime said, or missing with why), asked before a plan is read;
the default answer is `Unsupported`. The Claude Code runtime asks `claude auth status`, the Codex runtime looks for a
login in the runs' Codex home without reading it. Generation 22's record remains unchanged.

Generation 24 gives source fetchers back what the owner's plugins had on master, inside the safety model.
`Plugin.Context.pacing` lends the host's clock and wait (`Pacing.await(key, interval)`): one pacing per plugin for its
generation, which reserves the next slot per key and then waits on the host's clock, so a plugin keeps a crawl delay
without `System.nanoTime` or `Thread.sleep`; the testkit's pacing is virtual and only records the waits.
`Http.get(url, headers, parameters)` fills a credential into the URL's query as the request leaves
(`Http.Parameter`): the plugin never sees it, the URL the host logs or records holds no secret, and a hop to another
host drops it, as with hidden headers. The fetchers' `http` honours the `endpoints` grant the AI providers already had:
a host one of the plugin's URL settings names, read at each call. A 401, 402 and 403 or a marked bot challenge
(`cf-mitigated: challenge`) are `Refused` with the reason of a `Plugin.Failure.Denial`; `Denial.of` reads it back and
`SourceFetcher.Refusal.of` maps credentials or payment asked for to `NoEntitlement`, the rest to `BotChallenge`.
`SourceFetcher.Work.format` is the kind of copy asked for, when one is. Generation 23's record remains unchanged.

Generation 25 adds `AiFailure.Charged(failure, spent)`: a provider whose call failed although the upstream billed it
(a 2xx answer it cannot read as a turn but whose usage it can) reports the usage beside the failure. The host turns
it into the failure's own problem followed by `ModelClient.Charged`, so the admission reservation settles the tokens
actually spent instead of releasing them. The HTTP providers (`ai-anthropic`, `ai-openai`, `ai-local`) report it.
It is a data value only and obtains no authority. Generation 24's record remains unchanged.

Generation 26 gives the secret vaults (`keepassxc`, `1password`, `bitwarden`) what master's had, inside the safety model
(ADR 0124). `Processes.launch` runs the program one of the plugin's own settings names, only under the manifest's
`commands` grant, in an empty scratch folder with the host's base environment and the launch's entries; a
`Processes.Part.Hidden` credential is revealed by the host into the program's standard input or environment only.
`SecretVault.resolveAll` asks a vault for every reference of a generation at once, and the host asks each vault once,
after every plugin registered, so a vault behind a password or a hardware key unlocks once. Generation 25's record
remains unchanged.
