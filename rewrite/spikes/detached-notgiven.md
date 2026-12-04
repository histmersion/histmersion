# Spike: `Detached` and `NotGiven` transactions (M0, `persistence.md` §2, `capabilities.md` §4)

Run on 2026-12-04, Scala 3.10.2-RC2 with `-Werror -Wall -source:future -language:strictEquality`, no capture
checking. Sources: branch `m0-spikes`, `spikes/detached-notgiven/`.

`Transactor.read[A: Detached](work: ReadTx ?=> A)(using NotGiven[ReadTx])`; `Http.get(…)(using NotGiven[ReadTx])`;
`Detached` is a **positive list**: primitives, `String`, `Option`, `List`, `Vector`, pairs, and a product type when
every field has one (through its `Mirror`); nothing for functions, `Iterator`, `LazyList` or any other type.

| canary | result | error |
|---|---|---|
| `NestedTx` (`read` inside `read`) | fails | "No given instance of type scala.util.NotGiven[spike.tx.ReadTx] was found for parameter x$2 of method read" |
| `HttpInTx` | fails | "No given instance of type scala.util.NotGiven[spike.tx.ReadTx] was found for parameter x$2 of method get" |
| `IteratorResult` | fails | "No given instance of type spike.tx.Detached[Iterator[Int]] was found" |
| `FunctionResult` | fails | "No given instance of type spike.tx.Detached[() => Int] was found" |
| `LazyInsideRecord` (`Page(rows: LazyList[Row])`) | fails | "No given instance of type spike.tx.Detached[spike.tx.Page] was found" |
| valid: a `List[Row]`, an `Int`, read then fetch | compiles | |

## Decision for the plan

Both mechanisms work in plain types and catch what capture checking misses on untracked library types
(`capture-checking.md`: a plain `Iterator`, a JDBC object, an `ox.Ox` escape the capture checker). **`Detached` is kept
permanently** (not "until a canary proves the capture-checked one catches the same code": the capture checker cannot,
for library types), as a positive list in the kernel (records through `Mirror`, never a negative `NotGiven[A <:<
Iterator[?]]` list, which a `LazyList` inside a record would pass). `NotGiven[ReadTx]` stays on `read`/`write` and on
the I/O entry points.
