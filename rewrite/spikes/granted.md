# Spike: who may mint `Granted[P]` (M1, `design/features.md` §5, `design/capabilities.md` §3.5)

**Decided by the owner, 2026-12-04: design 3**, built with the three holes closed (no case class or enum case, so no
public `fromProduct`; the check in the factory's own expansion, not in an unused evidence; services name the case).

## The problem

Services in the model parts ask for a grant (`using Granted[Permission.DeleteSource]`), so the type must live where
every model part can see it: `domain-kernel`. Only the operations runtime, after authenticating and checking the
caller, may create one. Scala's `private[operations]` means "code in the *package* `com.histmersion.operations`",
not "code in the *project* `operations`", and a class can only be private to a package that encloses it; so
`private[operations]` on a class in `com.histmersion.domain.kernel` does not compile, and a class that does compile
with it has to be declared in a `com.histmersion.operations…` package. The owner declined the first proposal (an open
abstract class plus a new compiler rule refusing subclasses outside `operations`); this spike compares three designs
that need no new compiler rule.

## The base shape: a GADT of plain final classes

Every design below shares this shape (the owner's input): one sealed type, one case per permission, the case fixing
the type parameter.

```scala
sealed abstract class Granted[+P <: Permission](val principal: Principal) extends Authority

object Granted:
  final class DeleteSource <ACCESS> (principal: Principal) extends Granted[Permission.DeleteSource](principal)
  final class SourcesWrite <ACCESS> (principal: Principal) extends Granted[Permission.SourcesWrite](principal)
  …
```

- `sealed` closes the set: nobody defines a new kind of grant (`new Granted[Permission.DeleteSource](p) {}` is
  "Cannot extend sealed class Granted in a different source file"), a case ties `P` to a real permission, and the
  registry's matches over grants are exhaustive under `-Werror`.
- **`sealed` restricts who defines a case, not who obtains an instance.** Public cases would let any domain code
  write `new Granted.DeleteSource(p)`; each design below is this GADT plus one mechanism that controls access to the
  constructors (`<ACCESS>`).
- **The cases are plain `final class`es, never `case class`es or `enum` cases.** Found in the sketch: a case class or
  an enum case with a `private[operations]` constructor keeps a public `fromProduct` on its companion (the `Mirror`
  hook), so `Granted.DeleteSource.fromProduct(Tuple1(p))` compiles anywhere and builds a grant. `apply`, `new` and
  `copy` are refused; `fromProduct` is not. (Passing that forged value to a service happened to fail capture checking,
  because `fromProduct`'s result captures the unclassified root, but that is an accident of the synthetic signature,
  not a defence.) An enum would otherwise work: `case DeleteSource private[operations] (…) extends Granted[…]`
  compiles and refuses `Granted.DeleteSource(…)`.
- **A cast is the one hole no existing check closes**, in every design: no rule refuses `asInstanceOf`. Because `P`
  is erased, `read.asInstanceOf[Granted[Permission.DeleteSource]]` on a legitimately lent `Granted.SourcesRead` passes
  the JVM's checkcast. With the GADT, a service that names the **case** (`using Granted.DeleteSource`) turns that cast
  into a `ClassCastException` at the call, because the cases are distinct final classes. So service signatures name
  the case; `Granted[P]` stays the registry's generic type (`Operation[I, O, P]`, `Handler[I, O, P]`). Closing the
  cast at compile time would be a new rule (an `asInstanceOf` ban outside boundaries); it is not proposed here.

## How it was checked

A scratch build with the project's compiler and flags (Scala 3.10.2-RC2, `-language:experimental.captureChecking
-source:future -Werror -language:strictEquality -Yexplicit-nulls -WunstableInlineAccessors`), compiled project by
project as sbt would: a `domain-kernel` stand-in, an `operations` stand-in (`com.histmersion.operations.registry`
lending grants), a `library-model` stand-in (a service taking grants), then one probe file per attack, each compiled
against the three. The enforcement plugin is not in the scratch build, so what E-PKG does is read from its code
(`TypedRules.structure`, `Placement.admitsPackage`) and its canary (`canaries/compile/E-PKG`), not run.

The lending bracket is the same in all three (in `operations`):

```scala
object Authorizer:
  def deleting[A](principal: Principal)(work: Granted.DeleteSource ?=> A): A =
    work(using new Granted.DeleteSource(principal))
```

and capture checking refuses a grant leaving it, under every design, also across separately compiled projects:

```text
14 |    val later = Authorizer.deleting(principal)(() => service.delete("x"))
   |Capability `contextual$3` outlives its scope: it leaks into outer capture set 's1 which is owned by value later.
```

A closure that keeps only `grant.principal` (a pure `val`) does leave the bracket; that is data, not authority.

## Design 1: the GADT declared in an `operations` package, constructors `private[operations]`

```scala
package com.histmersion.operations.grant          // a file of domain-kernel

sealed abstract class Granted[+P <: Permission](val principal: Principal) extends Authority
object Granted:
  final class DeleteSource private[operations] (principal: Principal)
      extends Granted[Permission.DeleteSource](principal)
```

`operations` (package `com.histmersion.operations.registry`) writes `new Granted.DeleteSource(p)`; a model part:

```text
7 |  def a1(p: Principal) = new Granted.DeleteSource(p)
  |constructor DeleteSource cannot be accessed as a member of com.histmersion.operations.grant.Granted.DeleteSource from class AttacksOnA.
  |  private[operations] constructor DeleteSource can only be accessed from package com.histmersion.operations in package com.histmersion.
```

**What stops another project declaring `com.histmersion.operations…`: E-PKG, an existing rule.** The build passes
each project its package roots from `Architecture.scala` (`Part.roots` → `-P:histmersion:roots=…`, with
`-Xplugin-require:histmersion` so the plugin cannot be left out); `TypedRules.structure` refuses any package clause
outside them, in main **and test** sources ("project library (model) may declare packages under
com.histmersion.domain.library and com.histmersion.config.library only, not com.histmersion.operations.x"). Today only
`operations` has a root covering `com.histmersion.operations`. The two projects without the rules plugin
(`stainless-library`, `enforcement-rules`) do not see `domain-kernel`, and E-GRAPH stops them from gaining the edge.
There is **no** check that two projects' roots are disjoint: the roots are data in `project/` (owner-reviewed), not a
rule.

What it needs, all data in `Architecture.scala`, no rule: `domain-kernel` gains the root `com.histmersion.operations.grant`
(or the GADT goes into a new one-file kernel project with that root, which `domain-kernel` depends on); and the
model parts' contract suites, which cannot mint (E-PKG covers test sources), need a test-only dependency on a fixture
project (`com.histmersion.operations.testkit`), a kind of edge the generated graph does not have yet.

## Design 2: private constructors and a factory demanding `using Minting`

```scala
package com.histmersion.domain.kernel.grant
object Granted:
  final class DeleteSource private (principal: Principal) extends Granted[Permission.DeleteSource](principal)
  object DeleteSource:
    def apply(principal: Principal)(using Minting): DeleteSource = new DeleteSource(principal)

package com.histmersion.operations.minting        // a file of domain-kernel
final class Minting private[operations] () extends Authority
```

```text
8 |  def b1(p: Principal) = grantb.Granted.DeleteSource(p)
  |No given instance of type com.histmersion.operations.minting.Minting was found for parameter x$2 of method apply in object DeleteSource
9 |  def b2(p: Principal) = grantb.Granted.DeleteSource(p)(using new Minting())
  |  private[operations] constructor Minting can only be accessed from package com.histmersion.operations in package com.histmersion.
```

**The evidence's only instance cannot live "in a project only operations depends on".** The factory's signature names
`Minting`, so `Minting` is on `domain-kernel`'s class path and therefore, transitively, on every model part's; the
module graph cannot hide a type the kernel names. What is left to make its instance unreachable is again a
package-qualified constructor, so design 2 rests on design 1's mechanism (E-PKG over an `operations` package in
`domain-kernel`) with one more type. Two further findings:

- An abstract `private[minting] def seal()` on an open trait does not seal it: a class in another package implements
  it and compiles (probe `B3`).
- `(using ???)` or a cast compiles at the call site; it fails at run time before minting (the argument is evaluated,
  a cast to the final `Minting` is a checkcast), so it is not a forge, but it is not a compile error either.

What it adds over design 1: `Minting` is a capability the runtime can **lend** (`Minting^` in a bracket, checked like
the grants), e.g. to the agent engine to mint a run's narrowed grants without seeing `operations`. Its error message is
the weakest of the three ("No given instance of type Minting").

## Design 3: a macro check in the inline factory (Hearth)

```scala
package com.histmersion.domain.kernel.grant
object Granted:
  final class DeleteSource @publicInBinary private[grant] (principal: Principal)
      extends Granted[Permission.DeleteSource](principal)
  object DeleteSource:
    inline def apply(principal: Principal): DeleteSource =
      Minting.atOperations()
      new DeleteSource(principal)

object Minting:
  inline def atOperations(): Unit = ${ checkedSite }
```

`checkedSite` aborts unless the expansion's enclosing package is under `com.histmersion.operations` or the file is a
test source (`/src/test/`, the heuristic the rules plugin itself uses). In a model part:

```text
7 |  def c1(p: Principal) = grantc.Granted.DeleteSource(p)
  |Granted is minted only by the operations registry (rewrite/design/features.md §5), not in com.histmersion.domain.library.sources: take the Granted your caller lends (a `using` parameter) instead
```

`new Granted.DeleteSource(p)` outside the package is the access error of design 1; a contract suite under
`src/test/scala` mints and compiles. `@publicInBinary` keeps the inlined `new` free of an inline accessor
(`-WunstableInlineAccessors` is on).

- **The check must sit in the factory, not in an evidence parameter.** Found in the sketch: with `inline def
  apply(p)(using inline minting: Minting)` whose body does not use `minting`, `apply(p)(using ???)` compiles in a model
  part and mints, because an unused inline argument is never evaluated. An `inline given Minting = ${ … }` is therefore
  not a safe evidence on its own; the owner's "evidence" is the factory's expansion check.
- What it relies on: E-PKG, unchanged (`com.histmersion.operations` is already `operations`' root alone; the GADT
  stays in `domain-kernel`'s own `com.histmersion.domain.kernel.grant`, so no root changes); the source layout (a lane
  cannot add a source directory without editing `project/`); and `-Xcheck-macros`, already on.
- On Hearth: `Environment.enclosingScope` (its `Enclosure.Package`) gives the package, `Environment.currentPosition.file`
  the file; the sketch used `scala.quoted` directly. Reading the project's identity from `-Xmacro-settings` (Hearth's
  `Environment.XMacroSettings`, which reads the experimental `CompilationInfo.XmacroSettings` reflectively so that our
  code needs neither `-experimental` nor reflection, which E-REFLECT refuses) would add a check of the compiling
  project too; it needs a `Flags.scala` change and buys nothing E-PKG does not already give, so it is left out.
- Its canary is a `types/<case>/` canary (fails with the macro's message and no rule id), like the newtypes' literal
  check.

## Ranking

| | 1: package-private in an `operations` package | 2: `using Minting` | 3: macro check in the factory |
|---|---|---|---|
| new compiler rule | none | none | none |
| other enforcement change | `Architecture.scala`: a root for `domain-kernel` (or a new kernel project) and a test-only edge to a fixture project | the same | none |
| bypass by a lane | only by editing `project/` (owner-owned) or by code in `operations` | the same | the same, plus the macro's own correctness (one hole found and closed above) |
| error message | the compiler's access error, names `com.histmersion.operations` | "No given instance of type Minting" | our own sentence, with the remedy and the design reference |
| capture checking | the grant is lent, escapes refused | the same, and the minting authority itself can be lent | the same as 1 |
| tests mint by | the fixture project | the fixture project | writing the same factory call in `src/test` |
| cast forge (no check in any) | `ClassCastException` when services name the case | the same | the same |

## Recommendation

**Design 3**: the GADT of plain final classes in `domain-kernel`'s own package, constructors `@publicInBinary
private[grant]`, minted only through inline factories whose Hearth macro admits `com.histmersion.operations…` and test
sources; services name the case (`using Granted.DeleteSource`). It needs no compiler rule and no change to the build or
the architecture data, gives the clearest error, and its only trust beyond the compiler is one small macro with a
canary. Design 1 is the fallback if the owner prefers to trust the compiler's access check alone: it costs a root and a
new kind of test-only edge in `Architecture.scala`. Design 2 adds nothing to 1 except a lendable minting capability,
which design 3 can add later the same way (a `Minting^` lent by the registry, checked by the same macro) if the agent
engine needs to mint without `operations`.

Not built: the operations runtime's permission half waits for the owner's choice; `GrantEscapes` stays on its stub
until then.
