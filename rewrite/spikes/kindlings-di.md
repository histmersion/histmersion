# Spike: the composition wired with kindlings-di (M1, `design/dependencies.md` §2)

Question: does `kindlings-di` 0.4.1 wire the server's object graph when its leaves are the I/O capabilities
(`Files`, `Processes`, `Http`) lent by their brackets, under capture checking?

Proof: `modules/server/src/test/scala/com/histmersion/server/CompositionSpikeSuite.scala` (2/2 green), inside
`Http.open(client) { … }`:

- `DI.wire[A]` in a composition class whose members are the capabilities builds the graph;
- `DI.autowire[Shell](http, files, processes)` builds the same graph from the passed capabilities.

## What it takes

A component that holds a capability **is** a capability (`extends SharedCapability`), as the capture checker says of
any value capturing one. With plain classes (`final class Notes(files: Files)`) both forms fail, for two reasons:

1. our own: a constructor parameter typed `Notes` is pure, so a `Notes` capturing `Files` cannot be passed to it
   (`Found: Notes^{any}, Required: Notes`); a class with such fields must extend `Capability`
   (`class Composition needs to extend Capability since it has fields … with any in their types`);
2. Kindlings': `autowire` (and `plan`) bind each node to a `val` ascribed with the node's declared type, so the capture
   set the compiler would infer for `new Notes(files)` (`Notes^{files}`) is lost. A hand-written `val notes = new
   Notes(files)` compiles. Upstream issue draft below.

With components as capability classes both are moot, and E-CAPABILITY-MEMBER already constrains their public members.

## Decision (lane 2, the owner may veto)

Adopted: `server`'s composition is wired with `kindlings-di` (`DI.wire` in the composition class, `autowire` where a
graph is built from passed capabilities); every service, store facade and controller that holds a capability extends
`SharedCapability`. The side-effecting start-up order (config → data source → migrate → graph → bind) stays explicit
code around it.

## Upstream issue draft (kindlings, `di`)

> **autowire/plan ascribe a node's declared type and lose the capture set under capture checking.** With
> `-language:experimental.captureChecking`, `DI.autowire[Shell](files)` where `final class Notes(files: Files)` and
> `Files extends SharedCapability` fails with `Found: Notes{val files: Files^{any}}^{any} Required: Notes`, because
> the generated code binds `val notes: Notes = new Notes(files)`. Leaving the type to inference (or ascribing
> `Notes^`) would keep the capture set. Reproducer: the class above, `DI.autowire[Shell](Files.inMemory(…))`.
