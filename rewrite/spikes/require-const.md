# Spike: newtypes built only from literals (M0, `kernel.md` §1)

Run on 2026-12-04, Scala 3.10.2-RC2 with capture checking, Iron 3.4.1. Sources: branch `m0-spikes`,
`spikes/require-const/`.

## What was tried

1. `kernel.md` §1 as written, `inline def apply(inline literal: A): T = { compiletime.requireConst(literal); … }` in
   `trait Newtype[A, C]`: **does not compile**. "Found: (literal : A) Required: Boolean | Byte | Short | Int | Long |
   Float | Double | Char | String": `requireConst` needs a statically primitive type, and `A` is generic.
2. An inline match on `compiletime.erasedValue[A]` calling `requireConst(literal.asInstanceOf[String])` per base type
   (with `A <: Matchable`, required by `-source:future`): **fails on every literal**, "expected a constant value but
   found: \"hattusa_1990\".asInstanceOf[String]": the cast is not constant-folded.
3. Iron's compile-time refinement alone (`autoRefine(literal)` under `inline constraint: Constraint[A, C]`): checks a
   literal against a constraint at compile time, but **accepts a runtime value for a `Pure` newtype** (its test is
   constant `true`), so `Title(raw)` would compile anywhere.
4. **A macro** (`Literal.require`, 15 lines of quotes: the argument's tree must be a `Literal`, else
   `report.error`), called by `apply` before `autoRefine`: works.

| case (macro version) | result |
|---|---|
| `Citekey("hattusa_1990")`, `Title("Hattusa")`, `Year(-1274L)` | compile |
| `Citekey(raw)` (constrained, runtime value) | fails: "a newtype is built from a literal; parse raw through its companion instead" |
| `Title(raw)` (`Pure`, runtime value) | fails, same error |
| `Year(0L)` (literal breaking `Not[StrictEqual[0L]]`) | fails: Iron "Could not satisfy a constraint for type scala.Long" |

`-WunstableInlineAccessors` (in M-FLAGS) rejects a `private` macro implementation called from a public inline method
("Unstable inline accessor inline$requireImpl was generated"): the implementation must be public or
`private[kernel]` without an accessor.

## Decision for the plan

`kernel.md` §1's constructor is a macro, as `dependencies.md` §1.3 already lists ("the newtype's `requireConst`
constructor" among our Hearth macros): in M0 it is written on Hearth in the `newtype` project, with the error text
above, and its two canaries (runtime value into a `Pure` and into a constrained newtype). The `kernel.md` sketch's
`compiletime.requireConst(literal)` line is replaced by it.
