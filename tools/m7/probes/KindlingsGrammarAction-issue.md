# Parser `.pure` action crashes under capture checking

Draft for `kubuszok/kindlings`; not submitted.

With Scala 3.10.2-RC2, `kindlings-parser_3` 0.4.1 and its Hearth 0.4.6 dependency,
a grammar containing one `all(token).pure(value => value)` production fails while
expanding `Grammar.grammar` when capture checking is enabled. The same source compiles
with the flag absent. This does not require safe mode or an application compiler plugin.

The complete reproducer is [SafeGrammarAction.scala](SafeGrammarAction.scala).
From the Histmersion repository root:

```sh
scala-cli compile tools/m7/probes/SafeGrammarAction.scala --scala 3.10.2-RC2 --dependency com.kubuszok::kindlings-parser:0.4.1 --server=false
scala-cli compile tools/m7/probes/SafeGrammarAction.scala --scala 3.10.2-RC2 --dependency com.kubuszok::kindlings-parser:0.4.1 --server=false --scalac-option -language:experimental.captureChecking
```

Expected: both compile. Actual: the first exits 0; the second exits 1:

```text
Exception occurred while executing macro expansion.
java.lang.UnsupportedOperationException: init of empty list
at scala.collection.immutable.Nil$.init(List.scala:668)
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.action(GrammarExtractor.scala:194)
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.alternatives(GrammarExtractor.scala:275)
at hearth.kindlings.parser.internal.compiletime.GrammarExtractor$Extractor.statement(GrammarExtractor.scala:149)
```

`GrammarExtractor.action` obtains the action type's arguments through Hearth's
`UntypedType.typeArguments(UntypedType.dealias(...))`, then calls `types.init` and
`types.last` without checking whether the list is empty. The comparison establishes
an incompatibility with capture-checked action types; it does not yet establish
whether the correction belongs in that extractor, Hearth's type inspection, or the compiler.

A terminal `.map` production passes under the same compiler policy. A multi-production
free-text date grammar using `.pure` fails at the same line. Safe mode with separation
checking and explicit nulls, after explicitly trusting only the parser's entry objects,
also produces the same macro crash. Removing the safety flags or implementing an
alternative parser is not an application fix.

Requested upstream outcome: support this action under capture checking, with a regression
for both ordinary and capture-checked compilation. The separate collections-map gap is
unchanged. No dependency override, local artifact replacement or pin change has been made.
