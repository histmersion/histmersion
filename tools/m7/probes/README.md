# Media dependency safe-mode reproducers

`SafeMediaParser.scala` isolates the M7 S6 blocker with Scala 3.10.2-RC2 and
`com.kubuszok:kindlings-parser_3:0.4.1`. It is a failing dependency probe, outside the
application source directories, and supplies no application parser.

Place this source in `upstreams-media`'s main source directory and run
`sbt --client "upstreams-media/compile"` under the generated flags. Compilation refuses
both `Grammar.grammar` and the implicit `ParserEngine.option`:

```text
Cannot refer to method grammar in object Grammar from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value option in object ParserEngine from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

The minimal probe independently reports these two errors in
`target/m7-s6-safe-parser-probe.log`; the original date-grammar attempt reports them in
`target/m7-s6-date-compile2.log`. The dependency must provide a reviewed Scala 3 safe-mode
API upstream before this grammar can enter product sources. Removing safe mode, adding
an Histmersion safety annotation or changing parsers would violate the lane's rules.
The collections-map issue remains independently on hold. No dependency pin changes here.

`SafeMediaTransform.scala` independently tests the approved Chimney 2.1.2 dependency by
updating the SPI item's thumbnail field. Placed in `plugins-media`'s main source directory,
`sbt --client "plugins-media/compile"` exits 1 with:

```text
Cannot refer to method into in the top-level definitions in package dsl from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
Cannot refer to value default in object TransformerConfiguration from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

The observed output is `target/m7-s6-safe-transform-probe.log`. This probe also remains
outside product sources. Both dependency APIs need reviewed upstream safe-mode support;
the library allowances alone do not make those calls admissible.
