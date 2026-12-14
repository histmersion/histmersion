# Media dependency reproducers

`SafeMediaParser.scala` and `SafeMediaTransform.scala` retain the former M7 S6 safety
blockers with Scala 3.10.2-RC2, Kindlings 0.4.1 and Chimney 2.1.2. They remain outside
application source directories. The owner decision of 2026-12-14 now admits the reviewed
entry points through `SafeLibraryPhase`; the enforcement fixtures exercise both APIs
under the generated plugin policy, with unlisted and unrelated entries still refused.

Before that trust phase, the parser probe refused both `Grammar.grammar` and the
implicit `ParserEngine.option`:

```text
Cannot refer to method grammar in object Grammar from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value option in object ParserEngine from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

Historical logs: `target/m7-s6-safe-parser-probe.log` and
`target/m7-s6-date-compile2.log`. No dependency pin changes here. The collections-map
issue remains independently on hold.

The transformer probe updates the SPI item's thumbnail field. Its former refusal was:

```text
Cannot refer to method into in the top-level definitions in package dsl from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value default in object TransformerConfiguration from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

Historical log: `target/m7-s6-safe-transform-probe.log`.

## Grammar action compatibility

`SafeGrammarAction.scala` isolates the next blocker reached after admitting the parser
entry point: a single `.pure` action crashes in `GrammarExtractor.action`. It uses no
Histmersion API or compiler plugin. The same source compiles without capture checking.

```sh
scala-cli compile tools/m7/probes/SafeGrammarAction.scala --scala 3.10.2-RC2 --dependency com.kubuszok::kindlings-parser:0.4.1 --server=false
scala-cli compile tools/m7/probes/SafeGrammarAction.scala --scala 3.10.2-RC2 --dependency com.kubuszok::kindlings-parser:0.4.1 --server=false --scalac-option -language:experimental.captureChecking
```

The first command exits 0. The second exits 1 with:

```text
Exception occurred while executing macro expansion.
java.lang.UnsupportedOperationException: init of empty list
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
```

Safe mode with separation checking, explicit nulls and the reviewed trust phase also
fails with that crash. The full free-text date draft fails in `upstreams-media/compile`
at the same location. Logs: `target/m7-s6-action-without-capture.log`,
`target/m7-s6-action-capture-only.log`, `target/m7-s6-safe-action-probe.log` and
`target/m7-s6-date-grammar-gate.log`. No product parser or unfinished plugin sources
are committed. The [upstream issue draft](KindlingsGrammarAction-issue.md) records the
reproducer; nothing has been published on the owner's behalf.
